import { createTheme } from '@mui/material/styles';

// Same colors as Angular Material's prebuilt deeppurple-amber theme.
export const theme = createTheme({
  palette: {
    primary: { main: '#673ab7' },
    secondary: { main: '#ffd740', contrastText: 'rgba(0, 0, 0, 0.87)' },
    error: { main: '#f44336' },
  },
  typography: {
    fontFamily: 'Roboto, "Helvetica Neue", sans-serif',
    button: { textTransform: 'none' },
  },
});
