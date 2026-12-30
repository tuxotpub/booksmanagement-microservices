import Add from '@mui/icons-material/Add';
import Delete from '@mui/icons-material/Delete';
import Edit from '@mui/icons-material/Edit';
import Visibility from '@mui/icons-material/Visibility';
import Button from '@mui/material/Button';
import IconButton from '@mui/material/IconButton';
import LinearProgress from '@mui/material/LinearProgress';
import Paper from '@mui/material/Paper';
import Table from '@mui/material/Table';
import TableBody from '@mui/material/TableBody';
import TableCell from '@mui/material/TableCell';
import TableContainer from '@mui/material/TableContainer';
import TableHead from '@mui/material/TableHead';
import TablePagination from '@mui/material/TablePagination';
import TableRow from '@mui/material/TableRow';
import { useState } from 'react';
import { Link } from 'react-router';

import { DEFAULT_PAGE_SIZE, PAGE_SIZE_OPTIONS, StatusCountBadge, useCanEdit, type PageRequest } from '../../../shared';
import { authorLink, type Author } from '../data/author';
import { useAuthorPage, useDeleteAuthor } from '../data/author-queries';

/** One table row: the author plus what the template shows about its publications. */
export interface AuthorRow {
  readonly isni: string;
  readonly name: string;
  readonly surname: string;
  readonly email: string;
  readonly publicationCount: number;
  readonly pendingCount: number;
  readonly rejectedCount: number;
  readonly link: string;
  readonly editLink: string;
}

const COLUMNS = ['ISNI', 'Name', 'Surname', 'Email', 'Publications', ''];

/** Author table page. */
export default function AuthorList() {
  /** Create, edit and delete: librarians (the service enforces it too). */
  const editable = useCanEdit();

  /** The page shown or being loaded; the paginator changes it. */
  const [pageRequest, setPageRequest] = useState<PageRequest>({ page: 0, size: DEFAULT_PAGE_SIZE });

  /** GET /api/authors, one page; the last page loaded stays on screen while another one loads. */
  const authors = useAuthorPage(pageRequest);
  const deletion = useDeleteAuthor();

  const loaded = authors.isPlaceholderData ? undefined : authors.data;
  // The page is gone (its last author was deleted): go to the last one there is.
  if (loaded && loaded.page > 0 && loaded.content.length === 0) {
    setPageRequest({ page: Math.max(0, loaded.totalPages - 1), size: loaded.size });
  }

  const loadFailed = authors.isError;
  /** The rows, by ISNI (the service's order); empty until the first page is there or when loading failed. */
  const rows = loadFailed ? [] : (authors.data?.content ?? []).map(toRow);
  /** Number of authors on all pages. */
  const total = authors.data?.totalElements ?? 0;
  /** ISNI of the author whose delete failed, if any. */
  const deleteFailed = deletion.isError ? deletion.variables : null;

  return (
    <div className="page">
      <title>Authors</title>
      <div className="page-header">
        <h1>Authors</h1>
        {editable && (
          <Button variant="contained" component={Link} to={`${authorLink(null)}/new`} startIcon={<Add />}>
            New author
          </Button>
        )}
      </div>

      {authors.isFetching && <LinearProgress />}
      {loadFailed && (
        <p className="load-error error" role="alert">
          The authors could not be loaded.
        </p>
      )}
      {deleteFailed && (
        <p className="delete-error error" role="alert">
          Author {deleteFailed} could not be deleted.
        </p>
      )}

      <TableContainer component={Paper} elevation={2}>
        <Table>
          <TableHead>
            <TableRow>
              {COLUMNS.map((column) => (
                <TableCell key={column}>{column}</TableCell>
              ))}
            </TableRow>
          </TableHead>
          <TableBody>
            {rows.map((row) => (
              <TableRow key={row.isni}>
                <TableCell>{row.isni}</TableCell>
                <TableCell>
                  <Link to={row.link}>{row.name}</Link>
                </TableCell>
                <TableCell>{row.surname}</TableCell>
                <TableCell>{row.email}</TableCell>
                <TableCell>
                  {row.publicationCount}
                  <StatusCountBadge status="PENDING" count={row.pendingCount} />
                  <StatusCountBadge status="REJECTED" count={row.rejectedCount} />
                </TableCell>
                <TableCell className="row-actions">
                  <IconButton aria-label="View" component={Link} to={row.link}>
                    <Visibility />
                  </IconButton>
                  {editable && (
                    <>
                      <IconButton aria-label="Edit" component={Link} to={row.editLink}>
                        <Edit />
                      </IconButton>
                      <IconButton aria-label="Delete" onClick={() => deletion.mutate(row.isni)}>
                        <Delete />
                      </IconButton>
                    </>
                  )}
                </TableCell>
              </TableRow>
            ))}
            {rows.length === 0 && !authors.isPending && !loadFailed && (
              <TableRow>
                <TableCell className="no-data muted" colSpan={COLUMNS.length}>
                  No authors yet.
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <TablePagination
        component="div"
        aria-label="Pages of authors"
        count={total}
        page={total === 0 ? 0 : pageRequest.page}
        rowsPerPage={pageRequest.size}
        rowsPerPageOptions={PAGE_SIZE_OPTIONS}
        showFirstButton
        showLastButton
        onPageChange={(_, page) => setPageRequest({ ...pageRequest, page })}
        onRowsPerPageChange={(event) => {
          const size = Number(event.target.value);
          // keep the first author of the page on screen
          setPageRequest({ page: Math.floor((pageRequest.page * pageRequest.size) / size), size });
        }}
      />
    </div>
  );
}

function toRow(author: Author): AuthorRow {
  const publications = author.publications ?? [];
  const isni = author.isni ?? '';
  return {
    isni,
    // The name is the link to the page: never empty.
    name: author.name || `Author ${isni}`,
    surname: author.surname ?? '',
    email: author.email ?? '',
    publicationCount: publications.length,
    pendingCount: publications.filter((ref) => ref.status === 'PENDING').length,
    rejectedCount: publications.filter((ref) => ref.status === 'REJECTED').length,
    link: authorLink(isni),
    editLink: authorLink(isni, 'edit'),
  };
}
