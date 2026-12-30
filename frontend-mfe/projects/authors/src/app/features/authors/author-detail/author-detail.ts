import { Component, ChangeDetectionStrategy, DestroyRef, computed, inject, input, signal } from '@angular/core';
import { LowerCasePipe } from '@angular/common';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';

import { PUBLICATIONS_ROUTE, ReferenceStatus, referenceStatusHint, AuthSession, canEdit } from '@bm/shared';
import { authorLink, authorName } from '../data/author';
import { AuthorService } from '../data/author-service';
import { publicationLabel } from '../data/publication-lookup';

/** A referenced publication as the page shows it. */
export interface PublicationItem {
  readonly isbn: string;
  readonly label: string;
  /** `dd.MM.yyyy`, if known. */
  readonly releaseDate: string | null;
  readonly status: ReferenceStatus;
  readonly hint: string;
  /** The publication's page in the publications micro-frontend. Not shown for a rejected reference (no such page). */
  readonly link: string[];
}

/** Read-only page of one author, with its publications and their saga state (smart container). */
@Component({
  selector: 'app-author-detail',
  imports: [LowerCasePipe, RouterLink, MatButtonModule, MatCardModule, MatIconModule, MatProgressBarModule],
  templateUrl: './author-detail.html',
  styleUrl: './author-detail.css',
  changeDetection: ChangeDetectionStrategy.OnPush
})
export class AuthorDetail {

  private readonly authorService = inject(AuthorService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly session = inject(AuthSession);

  /** Edit and delete: librarians (the service enforces it too). */
  protected readonly editable = computed(() => canEdit(this.session.user()));

  /** The `:isni` path param, bound by the router. */
  readonly isni = input.required<string>();

  /** GET /api/authors/{isni}; reloaded by "Refresh" (pending references get confirmed asynchronously). */
  private readonly author = rxResource({
    params: () => this.isni(),
    stream: ({ params }) => this.authorService.getAuthor(params)
  });

  protected readonly loading = computed(() => this.author.isLoading());
  protected readonly value = computed(() => this.author.hasValue() ? this.author.value() : undefined);
  protected readonly fullName = computed(() => {
    const author = this.value();
    return author ? authorName(author) : '';
  });

  protected readonly notFound = computed(() =>
    this.author.status() === 'error' && (this.author.error() as HttpErrorResponse | undefined)?.status === 404);
  protected readonly loadFailed = computed(() => this.author.status() === 'error' && !this.notFound());
  protected readonly deleteFailed = signal(false);

  readonly publicationItems = computed<PublicationItem[]>(() => {
    // the author's copy of the publications' details; a reference without (stored before the copy existed) shows its ISBN
    return (this.value()?.publications ?? []).map(ref => {
      const status = ref.status ?? 'CONFIRMED';
      return {
        isbn: ref.isbn,
        label: publicationLabel(ref.isbn, ref.title),
        releaseDate: ref.releaseDate ?? null,
        status,
        hint: referenceStatusHint(status),
        link: ['/', PUBLICATIONS_ROUTE, ref.isbn]
      };
    });
  });

  protected readonly hasPending = computed(() => this.publicationItems().some(item => item.status === 'PENDING'));

  protected readonly listLink = authorLink(null);
  protected readonly editLink = computed(() => authorLink(this.isni(), 'edit'));

  refresh(): void {
    this.author.reload();
  }

  deleteAuthor(): void {
    this.deleteFailed.set(false);
    this.authorService.deleteAuthor(this.isni()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => this.router.navigate(this.listLink),
      error: () => this.deleteFailed.set(true)
    });
  }
}
