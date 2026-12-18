import Button from '@mui/material/Button';
import Card from '@mui/material/Card';
import CardActions from '@mui/material/CardActions';
import CardContent from '@mui/material/CardContent';
import CardHeader from '@mui/material/CardHeader';
import { Link } from 'react-router';

import { AUTHORS_ROUTE, PUBLICATIONS_ROUTE, appPath } from '../../shared';

/** Landing page. */
export default function Home() {
  return (
    <div className="page">
      <title>Books Manager</title>
      <div className="page-header">
        <h1>Books Manager</h1>
      </div>
      <div className="cards">
        <Card variant="outlined">
          <CardHeader title="Authors" />
          <CardContent>
            <p className="muted">Browse, create and edit authors and link them to their publications.</p>
          </CardContent>
          <CardActions>
            <Button variant="contained" component={Link} to={appPath(AUTHORS_ROUTE)}>
              Go to authors
            </Button>
          </CardActions>
        </Card>
        <Card variant="outlined">
          <CardHeader title="Publications" />
          <CardContent>
            <p className="muted">Browse, create and edit publications and link them to their authors.</p>
          </CardContent>
          <CardActions>
            <Button variant="contained" component={Link} to={appPath(PUBLICATIONS_ROUTE)}>
              Go to publications
            </Button>
          </CardActions>
        </Card>
      </div>
    </div>
  );
}
