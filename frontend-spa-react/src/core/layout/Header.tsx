import AccountCircle from '@mui/icons-material/AccountCircle';
import MenuBook from '@mui/icons-material/MenuBook';
import AppBar from '@mui/material/AppBar';
import Button from '@mui/material/Button';
import Toolbar from '@mui/material/Toolbar';
import { Link, NavLink } from 'react-router';

import { AUTHORS_ROUTE, PUBLICATIONS_ROUTE, appPath, useAuthSession, useUser } from '../../shared';

/** Toolbar with the navigation between the features, and sign-in / sign-out. */
export function Header() {
  const session = useAuthSession();
  const user = useUser();
  return (
    <AppBar position="static" color="default" elevation={0} className="toolbar">
      <Toolbar sx={{ gap: 2 }}>
        <Link className="brand" to="/">
          <MenuBook aria-hidden="true" /> Books Manager
        </Link>
        <nav className="nav">
          <Button component={NavLink} to={appPath(AUTHORS_ROUTE)}>
            Authors
          </Button>
          <Button component={NavLink} to={appPath(PUBLICATIONS_ROUTE)}>
            Publications
          </Button>
        </nav>
        <span className="spacer" />
        <div className="account">
          {user ? (
            <>
              <span className="user">
                <AccountCircle aria-hidden="true" /> {user.name}
              </span>
              {user.librarian && <span className="role">Librarian</span>}
              <Button type="button" onClick={() => session.logout()}>
                Sign out
              </Button>
            </>
          ) : (
            <Button type="button" onClick={() => session.login()}>
              Sign in
            </Button>
          )}
        </div>
      </Toolbar>
    </AppBar>
  );
}
