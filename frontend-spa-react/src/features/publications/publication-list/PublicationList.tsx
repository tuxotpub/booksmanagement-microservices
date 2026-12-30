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
import { publicationLink, type Publication } from '../data/publication';
import { usePublicationPage, useDeletePublication } from '../data/publication-queries';

/** One table row: the publication plus what the template shows about its authors. */
export interface PublicationRow {
  readonly isbn: string;
  readonly title: string;
  readonly releaseDate: string;
  readonly type: string;
  readonly authorCount: number;
  readonly pendingCount: number;
  readonly rejectedCount: number;
  readonly link: string;
  readonly editLink: string;
}

const COLUMNS = ['ISBN', 'Title', 'Release date', 'Type', 'Authors', ''];

/** Publication table page. */
export default function PublicationList() {
  /** Create, edit and delete: librarians (the service enforces it too). */
  const editable = useCanEdit();

  /** The page shown or being loaded; the paginator changes it. */
  const [pageRequest, setPageRequest] = useState<PageRequest>({ page: 0, size: DEFAULT_PAGE_SIZE });

  /** GET /api/books, one page; the last page loaded stays on screen while another one loads. */
  const publications = usePublicationPage(pageRequest);
  const deletion = useDeletePublication();

  const loaded = publications.isPlaceholderData ? undefined : publications.data;
  // The page is gone (its last publication was deleted): go to the last one there is.
  if (loaded && loaded.page > 0 && loaded.content.length === 0) {
    setPageRequest({ page: Math.max(0, loaded.totalPages - 1), size: loaded.size });
  }

  const loadFailed = publications.isError;
  /** The rows, by ISBN (the service's order); empty until the first page is there or when loading failed. */
  const rows = loadFailed ? [] : (publications.data?.content ?? []).map(toRow);
  /** Number of publications on all pages. */
  const total = publications.data?.totalElements ?? 0;
  /** ISBN of the publication whose delete failed, if any. */
  const deleteFailed = deletion.isError ? deletion.variables : null;

  return (
    <div className="page">
      <title>Publications</title>
      <div className="page-header">
        <h1>Publications</h1>
        {editable && (
          <Button variant="contained" component={Link} to={`${publicationLink(null)}/new`} startIcon={<Add />}>
            New publication
          </Button>
        )}
      </div>

      {publications.isFetching && <LinearProgress />}
      {loadFailed && (
        <p className="load-error error" role="alert">
          The publications could not be loaded.
        </p>
      )}
      {deleteFailed && (
        <p className="delete-error error" role="alert">
          Publication {deleteFailed} could not be deleted.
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
              <TableRow key={row.isbn}>
                <TableCell>{row.isbn}</TableCell>
                <TableCell>
                  <Link to={row.link}>{row.title}</Link>
                </TableCell>
                <TableCell>{row.releaseDate}</TableCell>
                <TableCell>{row.type}</TableCell>
                <TableCell>
                  {row.authorCount}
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
                      <IconButton aria-label="Delete" onClick={() => deletion.mutate(row.isbn)}>
                        <Delete />
                      </IconButton>
                    </>
                  )}
                </TableCell>
              </TableRow>
            ))}
            {rows.length === 0 && !publications.isPending && !loadFailed && (
              <TableRow>
                <TableCell className="no-data muted" colSpan={COLUMNS.length}>
                  No publications yet.
                </TableCell>
              </TableRow>
            )}
          </TableBody>
        </Table>
      </TableContainer>

      <TablePagination
        component="div"
        aria-label="Pages of publications"
        count={total}
        page={total === 0 ? 0 : pageRequest.page}
        rowsPerPage={pageRequest.size}
        rowsPerPageOptions={PAGE_SIZE_OPTIONS}
        showFirstButton
        showLastButton
        onPageChange={(_, page) => setPageRequest({ ...pageRequest, page })}
        onRowsPerPageChange={(event) => {
          const size = Number(event.target.value);
          // keep the first publication of the page on screen
          setPageRequest({ page: Math.floor((pageRequest.page * pageRequest.size) / size), size });
        }}
      />
    </div>
  );
}

function toRow(publication: Publication): PublicationRow {
  const authors = publication.authors ?? [];
  const isbn = publication.isbn ?? '';
  return {
    isbn,
    // The title is the link to the page: never empty.
    title: publication.title || `Publication ${isbn}`,
    releaseDate: publication.releaseDate ?? '',
    type: publication.type ?? '',
    authorCount: authors.length,
    pendingCount: authors.filter((ref) => ref.status === 'PENDING').length,
    rejectedCount: authors.filter((ref) => ref.status === 'REJECTED').length,
    link: publicationLink(isbn),
    editLink: publicationLink(isbn, 'edit'),
  };
}
