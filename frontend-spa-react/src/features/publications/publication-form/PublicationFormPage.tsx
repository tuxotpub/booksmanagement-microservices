import LinearProgress from '@mui/material/LinearProgress';
import { Navigate, useParams } from 'react-router';

import { publicationLink, blankPublication } from '../data/publication';
import { usePublication } from '../data/publication-queries';
import { PublicationForm } from './PublicationForm';

/**
 * Create and edit page: loads the publication of the `:isbn` path param (edit), or starts from a blank one on
 * `/publications/new`. A publication that cannot be loaded redirects to its page, which says what went wrong.
 */
export default function PublicationFormPage() {
  const isbn = useParams<{ isbn: string }>().isbn ?? null;
  const publication = usePublication(isbn);

  if (isbn === null) {
    return <PublicationForm publication={blankPublication()} />;
  }
  if (publication.isError) {
    return <Navigate to={publicationLink(isbn)} replace />;
  }
  if (!publication.data) {
    return <LinearProgress />;
  }
  // a fresh form (state) per publication
  return <PublicationForm key={isbn} publication={publication.data} />;
}
