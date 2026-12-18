import CssBaseline from '@mui/material/CssBaseline';
import LinearProgress from '@mui/material/LinearProgress';
import { ThemeProvider } from '@mui/material/styles';
import { QueryClientProvider, type QueryClient } from '@tanstack/react-query';
import { lazy, Suspense, type ReactNode } from 'react';
import { BrowserRouter, Navigate, Outlet, Route, Routes, useLocation } from 'react-router';

import { Header } from './core/layout/Header';
import { PageErrorBoundary } from './core/layout/PageErrorBoundary';
import { theme } from './core/theme';
import { AUTHORS_ROUTE, AuthContext, PUBLICATIONS_ROUTE, type AuthSession } from './shared';

// one chunk per feature (and per page inside it, see the features' *Routes.tsx)
const Home = lazy(() => import('./features/home/Home'));
const AuthorRoutes = lazy(() => import('./features/authors/AuthorRoutes'));
const PublicationRoutes = lazy(() => import('./features/publications/PublicationRoutes'));

/** The toolbar above the routed page; a page that crashes shows an error instead (cleared by navigating). */
function Layout() {
  const { pathname } = useLocation();
  return (
    <>
      <Header />
      <PageErrorBoundary resetKey={pathname}>
        <Suspense fallback={<LinearProgress />}>
          <Outlet />
        </Suspense>
      </PageErrorBoundary>
    </>
  );
}

/** The home page and one lazy-loaded feature per aggregate. */
export function AppRoutes() {
  return (
    <Routes>
      <Route element={<Layout />}>
        <Route index element={<Home />} />
        <Route path={`${AUTHORS_ROUTE}/*`} element={<AuthorRoutes />} />
        <Route path={`${PUBLICATIONS_ROUTE}/*`} element={<PublicationRoutes />} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Route>
    </Routes>
  );
}

/** Everything but the router: theme, session and server state (tests put a MemoryRouter around [AppRoutes]). */
export function AppProviders({
  session,
  queryClient,
  children,
}: {
  session: AuthSession;
  queryClient: QueryClient;
  children: ReactNode;
}) {
  return (
    <ThemeProvider theme={theme}>
      <CssBaseline />
      <AuthContext value={session}>
        <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
      </AuthContext>
    </ThemeProvider>
  );
}

/** Root component. */
export default function App({ session, queryClient }: { session: AuthSession; queryClient: QueryClient }) {
  return (
    <AppProviders session={session} queryClient={queryClient}>
      <BrowserRouter>
        <AppRoutes />
      </BrowserRouter>
    </AppProviders>
  );
}
