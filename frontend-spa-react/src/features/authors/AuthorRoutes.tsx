import { lazy } from 'react';
import { Route, Routes } from 'react-router';

import { LibrarianOnly } from '../../shared';
import { authorLink } from './data/author';

// each page is its own chunk
const AuthorList = lazy(() => import('./author-list/AuthorList'));
const AuthorDetail = lazy(() => import('./author-detail/AuthorDetail'));
const AuthorFormPage = lazy(() => import('./author-form/AuthorFormPage'));

/**
 * The authors feature, lazy-loaded at `/authors/*` (`AUTHORS_ROUTE`). Authors are addressed by ISNI
 * (`/authors/000000012146438X`). Create/edit pages: librarians (others are sent to the list, signed-out users to the
 * login).
 */
export default function AuthorRoutes() {
  const list = authorLink(null);
  return (
    <Routes>
      <Route index element={<AuthorList />} />
      <Route
        path="new"
        element={
          <LibrarianOnly otherwise={list}>
            <AuthorFormPage />
          </LibrarianOnly>
        }
      />
      <Route path=":isni" element={<AuthorDetail />} />
      <Route
        path=":isni/edit"
        element={
          <LibrarianOnly otherwise={list}>
            <AuthorFormPage />
          </LibrarianOnly>
        }
      />
    </Routes>
  );
}
