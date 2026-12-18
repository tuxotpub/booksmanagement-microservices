import { lazy } from 'react';
import { Route, Routes } from 'react-router';

import { LibrarianOnly } from '../../shared';
import { publicationLink } from './data/publication';

// each page is its own chunk
const PublicationList = lazy(() => import('./publication-list/PublicationList'));
const PublicationDetail = lazy(() => import('./publication-detail/PublicationDetail'));
const PublicationFormPage = lazy(() => import('./publication-form/PublicationFormPage'));

/**
 * The publications feature, lazy-loaded at `/publications/*` (`PUBLICATIONS_ROUTE`). Publications are addressed by ISBN
 * (`/publications/978-3-16-148410-0`). Create/edit pages: librarians (others are sent to the list, signed-out users to the
 * login).
 */
export default function PublicationRoutes() {
  const list = publicationLink(null);
  return (
    <Routes>
      <Route index element={<PublicationList />} />
      <Route
        path="new"
        element={
          <LibrarianOnly otherwise={list}>
            <PublicationFormPage />
          </LibrarianOnly>
        }
      />
      <Route path=":isbn" element={<PublicationDetail />} />
      <Route
        path=":isbn/edit"
        element={
          <LibrarianOnly otherwise={list}>
            <PublicationFormPage />
          </LibrarianOnly>
        }
      />
    </Routes>
  );
}
