import type { Employee } from './employee.model';

const api = 'http://localhost:9090';

async function request(path: string, method = 'GET', body?: unknown): Promise<Response> {
  const response = await fetch(`${api}${path}`, {
    method,
    ...(body !== undefined && {
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    }),
  });
  if (!response.ok) {
    throw new Error(`${method} ${path} failed with status ${response.status}`);
  }
  return response;
}

export async function saveEmployee(employee: Employee): Promise<Employee> {
  return (await request('/save/employee', 'POST', employee)).json();
}

export async function getEmployees(): Promise<Employee[]> {
  return (await request('/get/employee')).json();
}

export async function getEmployee(employeeId: number): Promise<Employee> {
  return (await request(`/get/employee/${employeeId}`)).json();
}

export async function updateEmployee(employee: Employee): Promise<Employee> {
  return (await request('/update/employee', 'PUT', employee)).json();
}

// The backend answers with an empty body, so there is nothing to parse.
export async function deleteEmployee(employeeId: number): Promise<void> {
  await request(`/delete/employee/${employeeId}`, 'DELETE');
}
