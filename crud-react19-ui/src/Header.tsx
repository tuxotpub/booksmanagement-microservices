import Box from '@mui/material/Box';
import Toolbar from '@mui/material/Toolbar';

export function Header() {
  return (
    <Toolbar
      component="header"
      disableGutters
      sx={{ px: 2, mb: 1.5, bgcolor: 'primary.main', color: 'primary.contrastText' }}
    >
      <Box component="span" sx={{ fontSize: 20, fontWeight: 500 }}>My Application</Box>
    </Toolbar>
  );
}
