export interface Employee {
  employeeId: number;
  employeeName: string;
  employeeContactNumber: string;
  employeeAddress: string;
  employeeGender: string;
  employeeDepartment: string;
  employeeSkills: string;
}

export const emptyEmployee: Employee = {
  employeeId: 0,
  employeeName: '',
  employeeContactNumber: '',
  employeeAddress: '',
  employeeGender: '',
  employeeDepartment: '',
  employeeSkills: '',
};
