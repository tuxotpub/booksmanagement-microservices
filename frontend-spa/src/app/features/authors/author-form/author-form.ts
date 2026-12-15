import { Component, ChangeDetectionStrategy, computed, inject, input, linkedSignal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { FormField, FormRoot, ValidationError, apply, disabled, form } from '@angular/forms/signals';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { firstValueFrom } from 'rxjs';

import { ISNI_EXAMPLE, saveErrors } from '../../../shared';
import { Author, PublicationRef, authorLink } from '../data/author';
import { AuthorService } from '../data/author-service';
import { PublicationLookup, PublicationOption, publicationLabel } from '../data/publication-lookup';
import { authorSchema, toAuthorFormModel, toAuthorRequest } from './author-form-model';

/**
 * Create and edit page (smart container). The route resolves `author` (blank with `isni: null` on
 * `/authors/new`), which the router binds to the `author` input; an ISNI means edit mode (PUT, not POST), in which
 * the ISNI cannot be changed.
 */
@Component({
  selector: 'app-author-form',
  imports: [
    FormRoot,
    FormField,
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatSelectModule
  ],
  templateUrl: './author-form.html',
  styleUrl: './author-form.css',
  changeDetection: ChangeDetectionStrategy.OnPush
})
export class AuthorForm {

  private readonly authorService = inject(AuthorService);
  private readonly publicationLookup = inject(PublicationLookup);
  private readonly router = inject(Router);

  /** Route data from `authorResolver`. */
  readonly author = input.required<Author>();

  /** Editable copy of the author; reset whenever another author is bound. */
  readonly model = linkedSignal(() => toAuthorFormModel(this.author()));

  readonly authorForm = form(this.model, path => {
    apply(path, authorSchema);
    disabled(path.isni, () => !this.model().isNew);
  }, {
    name: 'author',
    submission: { action: () => this.save() }
  });

  readonly isCreate = computed(() => this.model().isNew);

  /** The publications to choose from (GET /api/books). */
  private readonly publications = rxResource({ stream: () => this.publicationLookup.getPublications() });

  protected readonly lookupFailed = computed(() => this.publications.status() === 'error');

  /** Known publications plus the selected ones the lookup doesn't know (so they stay selectable). */
  protected readonly publicationOptions = computed<PublicationOption[]>(() => {
    const known = this.publications.hasValue() ? this.publications.value() : [];
    const knownIsbns = new Set(known.map(option => option.isbn));
    const own = new Map((this.author().publications ?? []).map(ref => [ref.isbn, ref]));
    const unknown = this.model().publicationIsbns.filter(isbn => !knownIsbns.has(isbn))
      .map(isbn => {
        const ref = own.get(isbn) ?? { isbn, title: null };
        return { isbn, label: publicationLabel(isbn, ref.title), publication: ref };
      });
    return [...known, ...unknown].sort((a, b) => a.label.localeCompare(b.label));
  });

  /** The details sent with each selected publication: the lookup's (current), else the author's own copy. */
  private readonly publicationDetails = computed(() => new Map<string, PublicationRef>([
    ...(this.author().publications ?? []).map(ref => [ref.isbn, ref] as const),
    ...this.publicationOptions().map(option => [option.isbn, option.publication] as const)
  ]));

  protected readonly isniExample = ISNI_EXAMPLE;

  /** Errors that belong to no field (the save failed). */
  protected readonly formErrors = computed(() => this.authorForm().errors());

  /** Cancel goes back to the author's page, or to the list when creating. */
  protected readonly cancelLink = computed(() => authorLink(this.isCreate() ? null : this.model().isni));

  /**
   * Submit action, run by `<form [formRoot]>` only when the form is valid. Shows the saved author on
   * success; otherwise returns the reason as a form-level error.
   */
  private async save(): Promise<ValidationError.WithOptionalFieldTree[] | undefined> {
    const model = this.model();
    let saved: Author;
    try {
      saved = await firstValueFrom(this.isCreate()
        ? this.authorService.createAuthor(toAuthorRequest(model, this.publicationDetails()))
        : this.authorService.updateAuthor(toAuthorRequest(model, this.publicationDetails())));
    } catch (err) {
      return saveErrors(err, this.authorForm);
    }
    await this.router.navigate(authorLink(saved.isni));
    return undefined;
  }
}
