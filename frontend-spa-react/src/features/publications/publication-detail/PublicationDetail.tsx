import ArrowBack from '@mui/icons-material/ArrowBack';
import Delete from '@mui/icons-material/Delete';
import Edit from '@mui/icons-material/Edit';
import Refresh from '@mui/icons-material/Refresh';
import Button from '@mui/material/Button';
import Card from '@mui/material/Card';
import CardContent from '@mui/material/CardContent';
import IconButton from '@mui/material/IconButton';
import LinearProgress from '@mui/material/LinearProgress';
import { Link, useNavigate, useParams } from 'react-router';

import {
  AUTHORS_ROUTE,
  ReferenceStatusBadge,
  appPath,
  isHttpStatus,
  useCanEdit,
  type ReferenceStatus,
} from '../../../shared';
import { authorLabel, fullName } from '../data/author-lookup';
import { publicationLink, type Publication } from '../data/publication';
import { useDeletePublication, usePublication } from '../data/publication-queries';

/** A referenced author as the page shows it. */
export interface AuthorItem {
  readonly isni: string;
  readonly label: string;
  readonly status: ReferenceStatus;
  /** The author's page in the authors feature. Not shown for a rejected reference (no such page). */
  readonly link: string;
}

/** Read-only page of one publication, with its authors and their saga state. */
export default function PublicationDetail() {
  /** The `:isbn` path param. */
  const isbn = useParams<{ isbn: string }>().isbn ?? '';
  const navigate = useNavigate();
  /** Edit and delete: librarians (the service enforces it too). */
  const editable = useCanEdit();

  /** GET /api/books/{isbn}; reloaded by "Refresh" (pending references get confirmed asynchronously). */
  const publication = usePublication(isbn);

  const deletion = useDeletePublication();
  const deletePublication = () => deletion.mutate(isbn, { onSuccess: () => navigate(publicationLink(null)) });

  const value = publication.data;
  const notFound = publication.isError && isHttpStatus(publication.error, 404);
  const loadFailed = publication.isError && !notFound;
  const items = authorItems(value);
  const hasPending = items.some((item) => item.status === 'PENDING');

  return (
    <div className="page">
      <title>Publication</title>
      <div className="page-header">
        <IconButton aria-label="Back to the publications" component={Link} to={publicationLink(null)}>
          <ArrowBack />
        </IconButton>
        <h1>{value?.title || `Publication ${isbn}`}</h1>
        {value && editable && (
          <div className="actions">
            <Button variant="contained" component={Link} to={publicationLink(isbn, 'edit')} startIcon={<Edit />}>
              Edit
            </Button>
            <Button variant="outlined" type="button" startIcon={<Delete />} onClick={deletePublication}>
              Delete
            </Button>
          </div>
        )}
      </div>

      {publication.isFetching && <LinearProgress />}
      {notFound && (
        <p className="not-found error" role="alert">
          Publication {isbn} does not exist.
        </p>
      )}
      {loadFailed && (
        <p className="load-error error" role="alert">
          The publication could not be loaded.
        </p>
      )}
      {deletion.isError && (
        <p className="delete-error error" role="alert">
          The publication could not be deleted.
        </p>
      )}

      {value && (
        <>
          <Card variant="outlined">
            <CardContent>
              <dl className="fields">
                <dt>ISBN</dt>
                <dd>{value.isbn}</dd>
                <dt>Title</dt>
                <dd>{value.title}</dd>
                <dt>Release date</dt>
                <dd>{value.releaseDate}</dd>
                <dt>Type</dt>
                <dd>{value.type}</dd>
                <dt>Description</dt>
                <dd className="description">{value.description}</dd>
              </dl>
            </CardContent>
          </Card>

          <div className="section-header">
            <h2>Authors</h2>
            {hasPending && (
              <Button type="button" startIcon={<Refresh />} onClick={() => void publication.refetch()}>
                Refresh
              </Button>
            )}
          </div>

          {hasPending && (
            <p className="pending-note muted">
              Pending links are confirmed asynchronously by the author service (or rejected if the author does not
              exist).
            </p>
          )}

          <ul className="references">
            {items.map((item) => (
              <li key={item.isni}>
                {item.status === 'REJECTED' ? <span>{item.label}</span> : <Link to={item.link}>{item.label}</Link>}
                <ReferenceStatusBadge status={item.status} />
              </li>
            ))}
            {items.length === 0 && <li className="muted">No authors.</li>}
          </ul>
        </>
      )}
    </div>
  );
}

/** The publication's copy of the authors' details; a reference without (stored before the copy existed) shows its ISNI. */
function authorItems(publication: Publication | undefined): AuthorItem[] {
  return (publication?.authors ?? []).map((ref) => ({
    isni: ref.isni,
    label: authorLabel(ref.isni, fullName(ref)),
    status: ref.status ?? 'CONFIRMED',
    link: appPath(AUTHORS_ROUTE, ref.isni),
  }));
}
