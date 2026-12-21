import { Link } from 'react-router';

export function LoadError() {
  return (
    <div className="container">
      <p role="alert">The employee could not be loaded.</p>
      <Link to="/employee-list">Go to Employee List</Link>
    </div>
  );
}
