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
  PUBLICATIONS_ROUTE,
  ReferenceStatusBadge,
  appPath,
  isHttpStatus,
  useCanEdit,
  type ReferenceStatus,
} from '../../../shared';
import { authorLink, authorName, type Author } from '../data/author';
import { useAuthor, useDeleteAuthor } from '../data/author-queries';
import { publicationLabel } from '../data/publication-lookup';

/** A referenced publication as the page shows it. */
export interface PublicationItem {
  readonly isbn: string;
  readonly label: string;
  /** `dd.MM.yyyy`, if known. */
  readonly releaseDate: string | null;
  readonly status: ReferenceStatus;
  /** The publication's page in the publications feature. Not shown for a rejected reference (no such page). */
  readonly link: string;
}

/** Read-only page of one author, with its publications and their saga state. */
export default function AuthorDetail() {
  /** The `:isni` path param. */
  const isni = useParams<{ isni: string }>().isni ?? '';
  const navigate = useNavigate();
  /** Edit and delete: librarians (the service enforces it too). */
  const editable = useCanEdit();

  /** GET /api/authors/{isni}; reloaded by "Refresh" (pending references get confirmed asynchronously). */
  const author = useAuthor(isni);

  const deletion = useDeleteAuthor();
  const deleteAuthor = () => deletion.mutate(isni, { onSuccess: () => navigate(authorLink(null)) });

  const value = author.data;
  const notFound = author.isError && isHttpStatus(author.error, 404);
  const loadFailed = author.isError && !notFound;
  const items = publicationItems(value);
  const hasPending = items.some((item) => item.status === 'PENDING');
  const title = (value && authorName(value)) || `Author ${isni}`;

  return (
    <div className="page">
      <title>Author</title>
      <div className="page-header">
        <IconButton aria-label="Back to the authors" component={Link} to={authorLink(null)}>
          <ArrowBack />
        </IconButton>
        <h1>{title}</h1>
        {value && editable && (
          <div className="actions">
            <Button variant="contained" component={Link} to={authorLink(isni, 'edit')} startIcon={<Edit />}>
              Edit
            </Button>
            <Button variant="outlined" type="button" startIcon={<Delete />} onClick={deleteAuthor}>
              Delete
            </Button>
          </div>
        )}
      </div>

      {author.isFetching && <LinearProgress />}
      {notFound && (
        <p className="not-found error" role="alert">
          Author {isni} does not exist.
        </p>
      )}
      {loadFailed && (
        <p className="load-error error" role="alert">
          The author could not be loaded.
        </p>
      )}
      {deletion.isError && (
        <p className="delete-error error" role="alert">
          The author could not be deleted.
        </p>
      )}

      {value && (
        <>
          <Card variant="outlined">
            <CardContent>
              <dl className="fields">
                <dt>ISNI</dt>
                <dd>{value.isni}</dd>
                <dt>Name</dt>
                <dd>{value.name}</dd>
                <dt>Surname</dt>
                <dd>{value.surname}</dd>
                <dt>Email</dt>
                <dd>{value.email}</dd>
              </dl>
            </CardContent>
          </Card>

          <div className="section-header">
            <h2>Publications</h2>
            {hasPending && (
              <Button type="button" startIcon={<Refresh />} onClick={() => void author.refetch()}>
                Refresh
              </Button>
            )}
          </div>

          {hasPending && (
            <p className="pending-note muted">
              Pending links are confirmed asynchronously by the publication service (or rejected if the publication does
              not exist).
            </p>
          )}

          <ul className="references">
            {items.map((item) => (
              <li key={item.isbn}>
                {item.status === 'REJECTED' ? <span>{item.label}</span> : <Link to={item.link}>{item.label}</Link>}
                {item.releaseDate && <span className="muted release-date">{item.releaseDate}</span>}
                <ReferenceStatusBadge status={item.status} />
              </li>
            ))}
            {items.length === 0 && <li className="muted">No publications.</li>}
          </ul>
        </>
      )}
    </div>
  );
}

/** The author's copy of the publications' details; a reference without (stored before the copy existed) shows its ISBN. */
function publicationItems(author: Author | undefined): PublicationItem[] {
  return (author?.publications ?? []).map((ref) => ({
    isbn: ref.isbn,
    label: publicationLabel(ref.isbn, ref.title),
    releaseDate: ref.releaseDate ?? null,
    status: ref.status ?? 'CONFIRMED',
    link: appPath(PUBLICATIONS_ROUTE, ref.isbn),
  }));
}
