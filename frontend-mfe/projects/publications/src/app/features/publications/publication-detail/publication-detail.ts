import { Component, ChangeDetectionStrategy, DestroyRef, computed, inject, input, signal } from '@angular/core';
import { LowerCasePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';

import { AUTHORS_ROUTE, ReferenceStatus, referenceStatusHint, AuthSession, canEdit } from '@bm/shared';
import { authorLabel, fullName } from '../data/author-lookup';
import { publicationLink } from '../data/publication';
import { PublicationService } from '../data/publication-service';

/** A referenced author as the page shows it. */
export interface AuthorItem {
  readonly isni: string;
  readonly label: string;
  readonly status: ReferenceStatus;
  readonly hint: string;
  /** The author's page in the authors micro-frontend. Not shown for a rejected reference (no such page). */
  readonly link: string[];
}

/** Read-only page of one publication, with its authors and their saga state (smart container). */
@Component({
  selector: 'app-publication-detail',
  imports: [LowerCasePipe, RouterLink, MatButtonModule, MatCardModule, MatIconModule, MatProgressBarModule],
  templateUrl: './publication-detail.html',
  styleUrl: './publication-detail.css',
  changeDetection: ChangeDetectionStrategy.OnPush
})
export class PublicationDetail {

  private readonly publicationService = inject(PublicationService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly session = inject(AuthSession);

  /** The `:isbn` path param, bound by the router. */
  readonly isbn = input.required<string>();

  /** GET /api/books/{isbn}; reloaded by "Refresh" (pending references get confirmed asynchronously). */
  private readonly publication = rxResource({
    params: () => this.isbn(),
    stream: ({ params }) => this.publicationService.getPublication(params)
  });

  protected readonly loading = computed(() => this.publication.isLoading());
  protected readonly value = computed(() => this.publication.hasValue() ? this.publication.value() : undefined);

  protected readonly notFound = computed(() =>
    this.publication.status() === 'error' && (this.publication.error() as HttpErrorResponse | undefined)?.status === 404);
  protected readonly loadFailed = computed(() => this.publication.status() === 'error' && !this.notFound());
  protected readonly deleteFailed = signal(false);

  readonly authorItems = computed<AuthorItem[]>(() => {
    // the publication's copy of the authors' details; a reference without (stored before the copy existed) shows its ISNI
    return (this.value()?.authors ?? []).map(ref => {
      const status = ref.status ?? 'CONFIRMED';
      return {
        isni: ref.isni,
        label: authorLabel(ref.isni, fullName(ref)),
        status,
        hint: referenceStatusHint(status),
        link: ['/', AUTHORS_ROUTE, ref.isni]
      };
    });
  });

  /** Edit and delete: librarians (the service enforces it too). */
  protected readonly editable = computed(() => canEdit(this.session.user()));

  protected readonly hasPending = computed(() => this.authorItems().some(item => item.status === 'PENDING'));

  protected readonly listLink = publicationLink(null);
  protected readonly editLink = computed(() => publicationLink(this.isbn(), 'edit'));

  refresh(): void {
    this.publication.reload();
  }

  deletePublication(): void {
    this.deleteFailed.set(false);
    this.publicationService.deletePublication(this.isbn()).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => this.router.navigate(this.listLink),
      error: () => this.deleteFailed.set(true)
    });
  }
}
