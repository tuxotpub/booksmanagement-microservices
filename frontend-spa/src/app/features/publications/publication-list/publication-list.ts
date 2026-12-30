import { Component, ChangeDetectionStrategy, DestroyRef, computed, effect, inject, linkedSignal, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';

import { AuthSession, DEFAULT_PAGE_SIZE, PAGE_SIZE_OPTIONS, Page, PageRequest, canEdit } from '../../../shared';
import { Publication, publicationLink } from '../data/publication';
import { PublicationService } from '../data/publication-service';

/** One table row: the publication plus what the template shows about its authors. */
export interface PublicationRow {
  readonly isbn: string;
  readonly title: string;
  readonly releaseDate: string;
  readonly type: string;
  readonly authorCount: number;
  readonly pendingCount: number;
  readonly rejectedCount: number;
  readonly link: string[];
  readonly editLink: string[];
}

const COLUMNS = ['isbn', 'title', 'releaseDate', 'type', 'authors', 'actions'];

/** Publication table page (smart container). */
@Component({
  selector: 'app-publication-list',
  imports: [RouterLink, MatButtonModule, MatIconModule, MatPaginatorModule, MatProgressBarModule, MatTableModule],
  templateUrl: './publication-list.html',
  styleUrl: './publication-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush
})
export class PublicationList {

  private readonly publicationService = inject(PublicationService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly session = inject(AuthSession);

  /** The page shown or being loaded; the paginator changes it. */
  protected readonly pageRequest = signal<PageRequest>({ page: 0, size: DEFAULT_PAGE_SIZE });

  /** GET /api/books, one page, loaded on creation and for every other page; `reload()` after a delete. */
  private readonly publications = rxResource({
    params: () => this.pageRequest(),
    stream: ({ params }) => this.publicationService.getPublications(params)
  });

  /** The last page loaded: stays on screen while another one loads. */
  private readonly lastPage = linkedSignal<Page<Publication> | undefined, Page<Publication> | undefined>({
    source: () => this.publications.hasValue() ? this.publications.value() : undefined,
    computation: (page, previous) => page ?? previous?.value
  });

  /** The rows, by ISBN (the service's order); empty until the first page is there or when loading failed. */
  protected readonly rows = computed<PublicationRow[]>(() =>
    this.loadFailed() ? [] : (this.lastPage()?.content ?? []).map(toRow));

  /** Number of publications on all pages. */
  protected readonly total = computed(() => this.lastPage()?.totalElements ?? 0);

  /** Create, edit and delete: librarians (the service enforces it too). */
  protected readonly editable = computed(() => canEdit(this.session.user()));

  protected readonly loading = computed(() => this.publications.isLoading());
  protected readonly loadFailed = computed(() => this.publications.status() === 'error');

  /** ISBN of the publication whose delete failed, if any. */
  protected readonly deleteFailed = signal<string | null>(null);

  protected readonly displayedColumns = COLUMNS;
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS;
  protected readonly newLink = publicationLink(null).concat('new');

  constructor() {
    // The page is gone (its last publication was deleted): go to the last one there is.
    effect(() => {
      const loaded = this.publications.hasValue() ? this.publications.value() : undefined;
      if (loaded && loaded.page > 0 && loaded.content.length === 0) {
        this.pageRequest.set({ page: Math.max(0, loaded.totalPages - 1), size: loaded.size });
      }
    });
  }

  showPage({ pageIndex, pageSize }: PageEvent): void {
    this.pageRequest.set({ page: pageIndex, size: pageSize });
  }

  deletePublication(isbn: string): void {
    this.deleteFailed.set(null);
    this.publicationService.deletePublication(isbn).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => this.publications.reload(),
      error: () => this.deleteFailed.set(isbn)
    });
  }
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
    pendingCount: authors.filter(ref => ref.status === 'PENDING').length,
    rejectedCount: authors.filter(ref => ref.status === 'REJECTED').length,
    link: publicationLink(isbn),
    editLink: publicationLink(isbn, 'edit')
  };
}
