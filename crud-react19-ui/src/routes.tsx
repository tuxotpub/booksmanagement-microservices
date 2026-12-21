import { Outlet, type LoaderFunctionArgs, type RouteObject } from 'react-router';
import { emptyEmployee, type Employee } from './employee.model';
import { getEmployee } from './employee.service';
import { Header } from './Header';
import { EmployeeForm } from './pages/EmployeeForm';
import { EmployeeList } from './pages/EmployeeList';
import { Home } from './pages/Home';
import { LoadError } from './pages/LoadError';

function App() {
  return (
    <>
      <Header />
      <Outlet />
    </>
  );
}

function employeeLoader({ params }: LoaderFunctionArgs): Promise<Employee> | Employee {
  return params.employeeId ? getEmployee(Number(params.employeeId)) : emptyEmployee;
}

export const routes: RouteObject[] = [
  {
    element: <App />,
    HydrateFallback: Header,
    children: [
      { index: true, element: <Home /> },
      {
        path: 'employee/:employeeId?',
        loader: employeeLoader,
        element: <EmployeeForm />,
        errorElement: <LoadError />,
      },
      { path: 'employee-list', element: <EmployeeList /> },
    ],
  },
];
