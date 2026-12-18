import { createTheme } from '@mui/material/styles';

/**
 * Material theme of the app (close to the Angular SPA's azure Material 3 look). CSS variables are on, so the global
 * styles (styles.css) use the palette as `var(--mui-palette-...)`.
 */
export const theme = createTheme({
  cssVariables: true,
  palette: {
    primary: { main: '#005cbb' },
    secondary: { main: '#565e71' },
    background: { default: '#fdfbff' },
  },
  shape: { borderRadius: 8 },
  typography: {
    fontFamily: 'Roboto, "Helvetica Neue", sans-serif',
  },
  components: {
    MuiButton: { defaultProps: { disableElevation: true }, styleOverrides: { root: { textTransform: 'none' } } },
    MuiTextField: { defaultProps: { fullWidth: true } },
  },
});
