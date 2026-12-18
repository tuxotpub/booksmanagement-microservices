import LinearProgress from '@mui/material/LinearProgress';
import { Navigate, useParams } from 'react-router';

import { authorLink, blankAuthor } from '../data/author';
import { useAuthor } from '../data/author-queries';
import { AuthorForm } from './AuthorForm';

/**
 * Create and edit page: loads the author of the `:isni` path param (edit), or starts from a blank one on
 * `/authors/new`. An author that cannot be loaded redirects to its page, which says what went wrong.
 */
export default function AuthorFormPage() {
  const isni = useParams<{ isni: string }>().isni ?? null;
  const author = useAuthor(isni);

  if (isni === null) {
    return <AuthorForm author={blankAuthor()} />;
  }
  if (author.isError) {
    return <Navigate to={authorLink(isni)} replace />;
  }
  if (!author.data) {
    return <LinearProgress />;
  }
  // a fresh form (state) per author
  return <AuthorForm key={isni} author={author.data} />;
}
