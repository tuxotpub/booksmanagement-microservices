import Button from '@mui/material/Button';
import Icon from '@mui/material/Icon';
import IconButton from '@mui/material/IconButton';
import Paper from '@mui/material/Paper';
import Table from '@mui/material/Table';
import TableBody from '@mui/material/TableBody';
import TableCell from '@mui/material/TableCell';
import TableContainer from '@mui/material/TableContainer';
import TableHead from '@mui/material/TableHead';
import TableRow from '@mui/material/TableRow';
import { useEffect, useState } from 'react';
import { Link } from 'react-router';
import type { Employee } from '../employee.model';
import { deleteEmployee, getEmployees } from '../employee.service';

const columns: { key: keyof Employee; label: string }[] = [
  { key: 'employeeId', label: 'Id' },
  { key: 'employeeName', label: 'Name' },
  { key: 'employeeContactNumber', label: 'Contact' },
  { key: 'employeeAddress', label: 'Address' },
  { key: 'employeeDepartment', label: 'Department' },
  { key: 'employeeGender', label: 'Gender' },
  { key: 'employeeSkills', label: 'Skills' },
];

export function EmployeeList() {
  const [employees, setEmployees] = useState<Employee[]>([]);

  useEffect(() => {
    let active = true;
    getEmployees()
      .then((result) => {
        if (active) setEmployees(result);
      })
      .catch(console.error);
    return () => {
      active = false;
    };
  }, []);

  async function handleDelete(employeeId: number) {
    try {
      await deleteEmployee(employeeId);
      setEmployees(await getEmployees());
    } catch (err) {
      console.error(err);
    }
  }

  return (
    <div className="container">
      <div className="mb-3">
        <Button variant="contained" color="secondary" component={Link} to="/employee">
          Go to Employee Form
        </Button>
      </div>

      <TableContainer component={Paper} elevation={8} square>
        <Table sx={{ '& tbody td': { py: 0.75 } }}>
          <TableHead>
            <TableRow>
              {columns.map(({ key, label }) => <TableCell key={key}>{label}</TableCell>)}
              <TableCell />
              <TableCell />
            </TableRow>
          </TableHead>
          <TableBody>
            {employees.map((employee) => (
              <TableRow key={employee.employeeId}>
                {columns.map(({ key }) => <TableCell key={key}>{employee[key]}</TableCell>)}
                <TableCell>
                  <IconButton
                    color="primary"
                    aria-label={`Edit ${employee.employeeName}`}
                    component={Link}
                    to={`/employee/${employee.employeeId}`}
                  >
                    <Icon>edit</Icon>
                  </IconButton>
                </TableCell>
                <TableCell>
                  <IconButton
                    color="error"
                    aria-label={`Delete ${employee.employeeName}`}
                    onClick={() => handleDelete(employee.employeeId)}
                  >
                    <Icon>delete</Icon>
                  </IconButton>
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      </TableContainer>
    </div>
  );
}
