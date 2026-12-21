import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createMemoryRouter } from 'react-router';
import { RouterProvider } from 'react-router/dom';
import { beforeEach, expect, test, vi } from 'vitest';
import type { Employee } from './employee.model';
import { routes } from './routes';

const ann: Employee = {
  employeeId: 5,
  employeeName: 'Ann',
  employeeContactNumber: '123',
  employeeAddress: 'Main St',
  employeeGender: 'F',
  employeeDepartment: 'IT',
  employeeSkills: 'Java,AWS',
};

// In-memory stand-in for the Spring backend.
let db: Employee[];
let calls: { method: string; path: string; body?: Employee }[];

beforeEach(() => {
  db = [ann];
  calls = [];
  vi.spyOn(globalThis, 'fetch').mockImplementation(async (url, init) => {
    const path = String(url).replace('http://localhost:9090', '');
    const method = init?.method ?? 'GET';
    const body = init?.body ? (JSON.parse(String(init.body)) as Employee) : undefined;
    calls.push({ method, path, body });
    const id = Number(path.split('/').pop());
    if (method === 'DELETE') {
      db = db.filter((employee) => employee.employeeId !== id);
      return new Response(null);
    }
    if (body) return Response.json(body);
    if (path === '/get/employee') return Response.json(db);
    const found = db.find((employee) => employee.employeeId === id);
    return found ? Response.json(found) : new Response(null, { status: 500 });
  });
});

function open(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  render(<RouterProvider router={router} />);
  return router;
}

test('home links to the employee form', async () => {
  const router = open('/');
  await userEvent.click(await screen.findByAltText('Simple CRUD operations'));
  await waitFor(() => expect(router.state.location.pathname).toBe('/employee'));
});

test('creates an employee and goes to the list', async () => {
  const router = open('/employee');
  await userEvent.type(await screen.findByLabelText('Employee Name'), 'Bob');
  await userEvent.click(screen.getByLabelText('M'));
  await userEvent.click(screen.getByLabelText('Choose your department'));
  await userEvent.click(await screen.findByRole('option', { name: 'Repair' }));
  await userEvent.click(screen.getByLabelText('Angular'));
  await userEvent.click(screen.getByLabelText('Java'));
  await userEvent.click(screen.getByRole('button', { name: 'Save' }));

  await waitFor(() => expect(router.state.location.pathname).toBe('/employee-list'));
  expect(calls.find((call) => call.method === 'POST')).toEqual({
    method: 'POST',
    path: '/save/employee',
    body: {
      employeeId: 0,
      employeeName: 'Bob',
      employeeContactNumber: '',
      employeeAddress: '',
      employeeGender: 'M',
      employeeDepartment: 'Repair',
      employeeSkills: 'Angular,Java',
    },
  });
});

test('edits an employee from the list', async () => {
  open('/employee-list');
  await userEvent.click(await screen.findByLabelText('Edit Ann'));
  expect(await screen.findByLabelText('Employee Name')).toHaveValue('Ann');
  expect(screen.getByLabelText('F')).toBeChecked();
  expect(screen.getByLabelText('AWS')).toBeChecked();
  expect(screen.getByLabelText('Angular')).not.toBeChecked();

  await userEvent.click(screen.getByLabelText('Java'));
  await userEvent.click(screen.getByRole('button', { name: 'Save' }));
  await waitFor(() =>
    expect(calls.find((call) => call.method === 'PUT')).toEqual({
      method: 'PUT',
      path: '/update/employee',
      body: { ...ann, employeeSkills: 'AWS' },
    }),
  );
});

test('deletes an employee and reloads the list', async () => {
  open('/employee-list');
  const row = (await screen.findByText('Ann')).closest('tr')!;
  await userEvent.click(within(row).getByLabelText('Delete Ann'));
  await waitFor(() => expect(screen.queryByText('Ann')).not.toBeInTheDocument());
  expect(calls).toContainEqual({ method: 'DELETE', path: '/delete/employee/5', body: undefined });
});

test('clear empties the form without saving', async () => {
  open('/employee/5');
  await screen.findByLabelText('Employee Name');
  await userEvent.click(screen.getByRole('button', { name: 'Clear' }));
  expect(screen.getByLabelText('Employee Name')).toHaveValue('');
  expect(screen.getByLabelText('Employee Id')).toHaveValue('5');
  expect(screen.getByLabelText('F')).not.toBeChecked();
  expect(calls.filter((call) => call.method !== 'GET')).toEqual([]);
});

test('shows a message when the employee cannot be loaded', async () => {
  vi.spyOn(console, 'error').mockImplementation(() => {});
  open('/employee/99');
  expect(await screen.findByRole('alert')).toHaveTextContent('could not be loaded');
});
