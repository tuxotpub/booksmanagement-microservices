import ArrowBack from '@mui/icons-material/ArrowBack';
import Button from '@mui/material/Button';
import Card from '@mui/material/Card';
import CardContent from '@mui/material/CardContent';
import IconButton from '@mui/material/IconButton';
import MenuItem from '@mui/material/MenuItem';
import TextField from '@mui/material/TextField';
import { useMemo, useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router';

import { saveErrorMessage } from '../../../shared';
import { authorLabel, fullName, type AuthorOption } from '../data/author-lookup';
import { publicationLink, type AuthorRef, type Publication } from '../data/publication';
import { useAuthorOptions, useSavePublication } from '../data/publication-queries';
import {
  toPublicationFormModel,
  toPublicationRequest,
  validatePublication,
  type PublicationFormModel,
} from './publication-form-model';

type TextKey = 'title' | 'isbn' | 'description' | 'releaseDate' | 'type';

/**
 * The publication form. [publication] has `isbn: null` when creating; an ISBN means edit mode (PUT, not POST), in
 * which the ISBN cannot be changed. Shows the saved publication on success, the reason as a form-level error otherwise.
 */
export function PublicationForm({ publication }: { publication: Publication }) {
  const navigate = useNavigate();

  /** Editable copy of the publication. */
  const [model, setModel] = useState<PublicationFormModel>(() => toPublicationFormModel(publication));
  /** Fields left once (their errors show from then on); all of them after a submit. */
  const [touched, setTouched] = useState<Partial<Record<TextKey, boolean>>>({});
  const [submitted, setSubmitted] = useState(false);

  const isCreate = model.isNew;
  const errors = validatePublication(model);
  const errorOf = (field: TextKey) => (submitted || touched[field] ? errors[field] : undefined);

  /** The authors to choose from (GET /api/authors). */
  const authors = useAuthorOptions();

  /** Known authors plus the selected ones the lookup doesn't know (so they stay selectable). */
  const authorOptions = useMemo<AuthorOption[]>(() => {
    const known = authors.data ?? [];
    const knownIsnis = new Set(known.map((option) => option.isni));
    const own = new Map((publication.authors ?? []).map((ref) => [ref.isni, ref]));
    const unknown = model.authorIsnis
      .filter((isni) => !knownIsnis.has(isni))
      .map((isni) => {
        const ref = own.get(isni) ?? { isni, name: null, surname: null, email: null };
        return { isni, label: authorLabel(isni, fullName(ref)), author: ref };
      });
    return [...known, ...unknown].sort((a, b) => a.label.localeCompare(b.label));
  }, [authors.data, publication.authors, model.authorIsnis]);

  /** The details sent with each selected author: the lookup's (current), else the publication's own copy. */
  const authorDetails = useMemo(
    () =>
      new Map<string, AuthorRef>([
        ...(publication.authors ?? []).map((ref) => [ref.isni, ref] as const),
        ...authorOptions.map((option) => [option.isni, option.author] as const),
      ]),
    [publication.authors, authorOptions],
  );

  const save = useSavePublication(isCreate);

  /** Cancel goes back to the publication's page, or to the list when creating. */
  const cancelLink = publicationLink(isCreate ? null : model.isbn);

  const update = (field: TextKey) => (event: { target: { value: string } }) =>
    setModel((current) => ({ ...current, [field]: event.target.value }));
  const blur = (field: TextKey) => () => setTouched((current) => ({ ...current, [field]: true }));

  const submit = (event: FormEvent) => {
    event.preventDefault();
    setSubmitted(true);
    if (Object.keys(errors).length === 0 && !save.isPending) {
      save.mutate(toPublicationRequest(model, authorDetails), {
        onSuccess: (saved) => navigate(publicationLink(saved.isbn)),
      });
    }
  };

  return (
    <div className="page">
      <title>{isCreate ? 'New publication' : 'Edit publication'}</title>
      <div className="page-header">
        <IconButton aria-label="Cancel" component={Link} to={cancelLink}>
          <ArrowBack />
        </IconButton>
        <h1>{isCreate ? 'New publication' : `Edit publication ${model.isbn}`}</h1>
      </div>

      <Card variant="outlined">
        <CardContent>
          <form className="form" noValidate onSubmit={submit} aria-label="publication">
            <TextField
              label="Title"
              value={model.title}
              required
              onChange={update('title')}
              onBlur={blur('title')}
              error={!!errorOf('title')}
              helperText={errorOf('title')}
            />

            <div className="row">
              <TextField
                label="ISBN"
                value={model.isbn}
                disabled={!isCreate}
                required
                onChange={update('isbn')}
                onBlur={blur('isbn')}
                error={!!errorOf('isbn')}
                helperText={errorOf('isbn')}
              />
              <TextField
                label="Release date"
                type="date"
                value={model.releaseDate}
                onChange={update('releaseDate')}
                slotProps={{ inputLabel: { shrink: true } }}
              />
              <TextField
                label="Type"
                value={model.type}
                onChange={update('type')}
                onBlur={blur('type')}
                error={!!errorOf('type')}
                helperText={errorOf('type')}
              />
            </div>

            <TextField
              label="Description"
              value={model.description}
              multiline
              minRows={3}
              onChange={update('description')}
              onBlur={blur('description')}
              error={!!errorOf('description')}
              helperText={errorOf('description')}
            />

            <TextField
              select
              label="Authors"
              value={model.authorIsnis}
              onChange={(event) => {
                const value = event.target.value as unknown as string | string[];
                setModel((current) => ({
                  ...current,
                  authorIsnis: typeof value === 'string' ? value.split(',') : value,
                }));
              }}
              helperText={
                authors.isError
                  ? 'The author list could not be loaded; only the current links are shown.'
                  : 'New links stay pending until the author service confirms them.'
              }
              slotProps={{
                select: {
                  multiple: true,
                  renderValue: (selected) =>
                    (selected as string[])
                      .map((isni) => authorOptions.find((option) => option.isni === isni)?.label ?? isni)
                      .join(', '),
                },
                formHelperText: { className: authors.isError ? 'lookup-error' : undefined },
              }}
            >
              {authorOptions.map((option) => (
                <MenuItem key={option.isni} value={option.isni}>
                  {option.label}
                </MenuItem>
              ))}
            </TextField>

            {save.isError && (
              <p className="form-error error" role="alert">
                {saveErrorMessage(save.error)}
              </p>
            )}

            <div className="actions form-actions">
              <Button variant="outlined" component={Link} to={cancelLink}>
                Cancel
              </Button>
              <Button variant="contained" type="submit" disabled={save.isPending}>
                Save
              </Button>
            </div>
          </form>
        </CardContent>
      </Card>
    </div>
  );
}
