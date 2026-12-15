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

import { saveErrors } from '../../../shared';
import { AuthorLookup, AuthorOption, authorLabel, fullName } from '../data/author-lookup';
import { AuthorRef } from '../data/publication';
import { Publication, publicationLink } from '../data/publication';
import { PublicationService } from '../data/publication-service';
import { publicationSchema, toPublicationFormModel, toPublicationRequest } from './publication-form-model';

/**
 * Create and edit page (smart container). The route resolves `publication` (blank with `isbn: null`
 * on `/publications/new`), which the router binds to the `publication` input; an ISBN means edit mode, in which
 * the ISBN cannot be changed.
 */
@Component({
  selector: 'app-publication-form',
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
  templateUrl: './publication-form.html',
  styleUrl: './publication-form.css',
  changeDetection: ChangeDetectionStrategy.OnPush
})
export class PublicationForm {

  private readonly publicationService = inject(PublicationService);
  private readonly authorLookup = inject(AuthorLookup);
  private readonly router = inject(Router);

  /** Route data from `publicationResolver`. */
  readonly publication = input.required<Publication>();

  /** Editable copy of the publication; reset whenever another publication is bound. */
  readonly model = linkedSignal(() => toPublicationFormModel(this.publication()));

  readonly publicationForm = form(this.model, path => {
    apply(path, publicationSchema);
    disabled(path.isbn, () => !this.model().isNew);
  }, {
    name: 'publication',
    submission: { action: () => this.save() }
  });

  readonly isCreate = computed(() => this.model().isNew);

  /** The authors to choose from (GET /api/authors). */
  private readonly authors = rxResource({ stream: () => this.authorLookup.getAuthors() });

  protected readonly lookupFailed = computed(() => this.authors.status() === 'error');

  /** Known authors plus the selected ones the lookup doesn't know (so they stay selectable). */
  protected readonly authorOptions = computed<AuthorOption[]>(() => {
    const known = this.authors.hasValue() ? this.authors.value() : [];
    const knownIsnis = new Set(known.map(option => option.isni));
    const own = new Map((this.publication().authors ?? []).map(ref => [ref.isni, ref]));
    const unknown = this.model().authorIsnis.filter(isni => !knownIsnis.has(isni)).map(isni => {
      const ref = own.get(isni) ?? { isni, name: null, surname: null, email: null };
      return { isni, label: authorLabel(isni, fullName(ref)), author: ref };
    });
    return [...known, ...unknown].sort((a, b) => a.label.localeCompare(b.label));
  });

  /** The details sent with each selected author: the lookup's (current), else the publication's own copy. */
  private readonly authorDetails = computed(() => new Map<string, AuthorRef>([
    ...(this.publication().authors ?? []).map(ref => [ref.isni, ref] as const),
    ...this.authorOptions().map(option => [option.isni, option.author] as const)
  ]));

  /** Errors that belong to no field (the save failed). */
  protected readonly formErrors = computed(() => this.publicationForm().errors());

  /** Cancel goes back to the publication's page, or to the list when creating. */
  protected readonly cancelLink = computed(() => publicationLink(this.isCreate() ? null : this.model().isbn));

  /**
   * Submit action, run by `<form [formRoot]>` only when the form is valid. Shows the saved publication on
   * success; otherwise returns the reason as a form-level error.
   */
  private async save(): Promise<ValidationError.WithOptionalFieldTree[] | undefined> {
    const request = toPublicationRequest(this.model(), this.authorDetails());
    let saved: Publication;
    try {
      saved = await firstValueFrom(this.isCreate()
        ? this.publicationService.createPublication(request)
        : this.publicationService.updatePublication(request));
    } catch (err) {
      return saveErrors(err, this.publicationForm);
    }
    await this.router.navigate(publicationLink(saved.isbn));
    return undefined;
  }
}
