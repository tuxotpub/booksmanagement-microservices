import ArrowBack from '@mui/icons-material/ArrowBack';
import Mail from '@mui/icons-material/Mail';
import Button from '@mui/material/Button';
import Card from '@mui/material/Card';
import CardContent from '@mui/material/CardContent';
import IconButton from '@mui/material/IconButton';
import InputAdornment from '@mui/material/InputAdornment';
import MenuItem from '@mui/material/MenuItem';
import TextField from '@mui/material/TextField';
import { useMemo, useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router';

import { ISNI_EXAMPLE, saveErrorMessage } from '../../../shared';
import { authorLink, type Author, type PublicationRef } from '../data/author';
import { usePublicationOptions, useSaveAuthor } from '../data/author-queries';
import { publicationLabel, type PublicationOption } from '../data/publication-lookup';
import { toAuthorFormModel, toAuthorRequest, validateAuthor, type AuthorFormModel } from './author-form-model';

type TextKey = 'isni' | 'name' | 'surname' | 'email';

/**
 * The author form. [author] has `isni: null` when creating; an ISNI means edit mode (PUT, not POST), in which the
 * ISNI cannot be changed. Shows the saved author on success, the reason as a form-level error otherwise.
 */
export function AuthorForm({ author }: { author: Author }) {
  const navigate = useNavigate();

  /** Editable copy of the author. */
  const [model, setModel] = useState<AuthorFormModel>(() => toAuthorFormModel(author));
  /** Fields left once (their errors show from then on); all of them after a submit. */
  const [touched, setTouched] = useState<Partial<Record<TextKey, boolean>>>({});
  const [submitted, setSubmitted] = useState(false);

  const isCreate = model.isNew;
  const errors = validateAuthor(model);
  const errorOf = (field: TextKey) => (submitted || touched[field] ? errors[field] : undefined);

  /** The publications to choose from (GET /api/books). */
  const publications = usePublicationOptions();

  /** Known publications plus the selected ones the lookup doesn't know (so they stay selectable). */
  const publicationOptions = useMemo<PublicationOption[]>(() => {
    const known = publications.data ?? [];
    const knownIsbns = new Set(known.map((option) => option.isbn));
    const own = new Map((author.publications ?? []).map((ref) => [ref.isbn, ref]));
    const unknown = model.publicationIsbns
      .filter((isbn) => !knownIsbns.has(isbn))
      .map((isbn) => {
        const ref = own.get(isbn) ?? { isbn, title: null };
        return { isbn, label: publicationLabel(isbn, ref.title), publication: ref };
      });
    return [...known, ...unknown].sort((a, b) => a.label.localeCompare(b.label));
  }, [publications.data, author.publications, model.publicationIsbns]);

  /** The details sent with each selected publication: the lookup's (current), else the author's own copy. */
  const publicationDetails = useMemo(
    () =>
      new Map<string, PublicationRef>([
        ...(author.publications ?? []).map((ref) => [ref.isbn, ref] as const),
        ...publicationOptions.map((option) => [option.isbn, option.publication] as const),
      ]),
    [author.publications, publicationOptions],
  );

  const save = useSaveAuthor(isCreate);

  /** Cancel goes back to the author's page, or to the list when creating. */
  const cancelLink = authorLink(isCreate ? null : model.isni);

  const update = (field: TextKey) => (event: { target: { value: string } }) =>
    setModel((current) => ({ ...current, [field]: event.target.value }));
  const blur = (field: TextKey) => () => setTouched((current) => ({ ...current, [field]: true }));

  const submit = (event: FormEvent) => {
    event.preventDefault();
    setSubmitted(true);
    if (Object.keys(errors).length === 0 && !save.isPending) {
      save.mutate(toAuthorRequest(model, publicationDetails), {
        onSuccess: (saved) => navigate(authorLink(saved.isni)),
      });
    }
  };

  return (
    <div className="page">
      <title>{isCreate ? 'New author' : 'Edit author'}</title>
      <div className="page-header">
        <IconButton aria-label="Cancel" component={Link} to={cancelLink}>
          <ArrowBack />
        </IconButton>
        <h1>{isCreate ? 'New author' : `Edit author ${model.isni}`}</h1>
      </div>

      <Card variant="outlined">
        <CardContent>
          <form className="form" noValidate onSubmit={submit} aria-label="author">
            <TextField
              label="ISNI"
              value={model.isni}
              disabled={!isCreate}
              placeholder={ISNI_EXAMPLE}
              required
              onChange={update('isni')}
              onBlur={blur('isni')}
              error={!!errorOf('isni')}
              helperText={
                errorOf('isni') ??
                (isCreate ? 'International Standard Name Identifier; it cannot be changed later.' : undefined)
              }
            />
            <TextField
              label="Name"
              value={model.name}
              required
              onChange={update('name')}
              onBlur={blur('name')}
              error={!!errorOf('name')}
              helperText={errorOf('name')}
            />
            <TextField
              label="Surname"
              value={model.surname}
              required
              onChange={update('surname')}
              onBlur={blur('surname')}
              error={!!errorOf('surname')}
              helperText={errorOf('surname')}
            />
            <TextField
              label="Email"
              type="email"
              value={model.email}
              required
              onChange={update('email')}
              onBlur={blur('email')}
              error={!!errorOf('email')}
              helperText={errorOf('email')}
              slotProps={{
                input: {
                  endAdornment: (
                    <InputAdornment position="end">
                      <Mail />
                    </InputAdornment>
                  ),
                },
              }}
            />
            <TextField
              select
              label="Publications"
              value={model.publicationIsbns}
              onChange={(event) => {
                const value = event.target.value as unknown as string | string[];
                setModel((current) => ({
                  ...current,
                  publicationIsbns: typeof value === 'string' ? value.split(',') : value,
                }));
              }}
              helperText={
                publications.isError
                  ? 'The publication list could not be loaded; only the current links are shown.'
                  : 'New links stay pending until the publication service confirms them.'
              }
              slotProps={{
                select: {
                  multiple: true,
                  renderValue: (selected) =>
                    (selected as string[])
                      .map((isbn) => publicationOptions.find((option) => option.isbn === isbn)?.label ?? isbn)
                      .join(', '),
                },
                formHelperText: { className: publications.isError ? 'lookup-error' : undefined },
              }}
            >
              {publicationOptions.map((option) => (
                <MenuItem key={option.isbn} value={option.isbn}>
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
