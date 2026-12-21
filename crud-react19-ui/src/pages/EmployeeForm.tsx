import Button from '@mui/material/Button';
import Checkbox from '@mui/material/Checkbox';
import Divider from '@mui/material/Divider';
import FormControlLabel from '@mui/material/FormControlLabel';
import Icon from '@mui/material/Icon';
import InputAdornment from '@mui/material/InputAdornment';
import MenuItem from '@mui/material/MenuItem';
import Radio from '@mui/material/Radio';
import RadioGroup from '@mui/material/RadioGroup';
import TextField from '@mui/material/TextField';
import { useState, type SubmitEvent } from 'react';
import { Link, useLoaderData, useNavigate } from 'react-router';
import { emptyEmployee, type Employee } from '../employee.model';
import { saveEmployee, updateEmployee } from '../employee.service';

const departments = ['IT', 'Network', 'Repair'];
const skillOptions = ['Java', 'Angular', 'Spring Boot', 'AWS'];

export function EmployeeForm() {
  const loaded = useLoaderData<Employee>();
  // Remount when switching between employees (or to the empty form) so no edits carry over.
  return <Form key={loaded.employeeId} initial={loaded} />;
}

function Form({ initial }: { initial: Employee }) {
  const navigate = useNavigate();
  const [employee, setEmployee] = useState(initial);
  const skills = employee.employeeSkills ? employee.employeeSkills.split(',') : [];

  function setField(field: keyof Employee, value: string) {
    setEmployee((current) => ({ ...current, [field]: value }));
  }

  function toggleSkill(skill: string, checked: boolean) {
    const next = checked ? [...skills, skill] : skills.filter((item) => item !== skill);
    setField('employeeSkills', next.join(','));
  }

  async function handleSubmit(event: SubmitEvent) {
    event.preventDefault();
    try {
      await (employee.employeeId > 0 ? updateEmployee(employee) : saveEmployee(employee));
      navigate('/employee-list');
    } catch (err) {
      console.error(err);
    }
  }

  function textField(field: keyof Employee, label: string, icon: string, disabled = false) {
    return (
      <TextField
        fullWidth
        sx={{ mb: 2.5 }}
        label={label}
        placeholder={label}
        name={field}
        // The backend may return null for fields that were never filled in.
        value={employee[field] ?? ''}
        onChange={(event) => setField(field, event.target.value)}
        disabled={disabled}
        slotProps={{
          input: {
            endAdornment: <InputAdornment position="end"><Icon>{icon}</Icon></InputAdornment>,
          },
        }}
      />
    );
  }

  return (
    <div className="container">
      <div className="text-end">
        <Button variant="contained" color="secondary" component={Link} to="/employee-list">
          Go to Employee List
        </Button>
      </div>

      <div className="card p-5 mt-2 mb-3">
        <form onSubmit={handleSubmit}>
          {textField('employeeId', 'Employee Id', 'sentiment_very_satisfied', true)}
          {textField('employeeName', 'Employee Name', 'person')}
          {textField('employeeContactNumber', 'Contact Number', 'call')}
          {textField('employeeAddress', 'Address', 'apartment')}

          <TextField
            select
            fullWidth
            variant="filled"
            sx={{ mb: 2.5 }}
            label="Choose your department"
            name="employeeDepartment"
            value={employee.employeeDepartment ?? ''}
            onChange={(event) => setField('employeeDepartment', event.target.value)}
          >
            {departments.map((department) => (
              <MenuItem key={department} value={department}>{department}</MenuItem>
            ))}
          </TextField>

          <div className="d-flex align-items-center gap-3">
            <span id="gender-label">Gender</span>
            <RadioGroup
              row
              aria-labelledby="gender-label"
              name="employeeGender"
              value={employee.employeeGender ?? ''}
              onChange={(event) => setField('employeeGender', event.target.value)}
            >
              <FormControlLabel value="M" control={<Radio color="secondary" />} label="M" />
              <FormControlLabel value="F" control={<Radio color="secondary" />} label="F" />
            </RadioGroup>
          </div>

          <div className="mt-2">
            {textField('employeeSkills', 'Employee Skills', 'menu_book', true)}
          </div>

          <div role="group" aria-labelledby="skills-label">
            <span id="skills-label">Skills</span>
            <div>
              {skillOptions.map((skill) => (
                <FormControlLabel
                  key={skill}
                  label={skill}
                  control={
                    <Checkbox
                      color="secondary"
                      checked={skills.includes(skill)}
                      onChange={(event) => toggleSkill(skill, event.target.checked)}
                    />
                  }
                />
              ))}
            </div>
          </div>

          <Divider />

          <div className="text-center mt-3">
            <Button
              variant="contained"
              color="inherit"
              sx={{ bgcolor: 'common.white' }}
              className="m-2"
              onClick={() => setEmployee({ ...emptyEmployee, employeeId: employee.employeeId })}
            >
              Clear
            </Button>
            <Button type="submit" variant="contained" className="m-2">Save</Button>
          </div>
        </form>
      </div>
    </div>
  );
}
