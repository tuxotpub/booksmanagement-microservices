import { Component, ChangeDetectionStrategy, DestroyRef, computed, effect, inject, linkedSignal, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';

import { AuthSession, DEFAULT_PAGE_SIZE, PAGE_SIZE_OPTIONS, Page, PageRequest, canEdit } from '../../../shared';
import { Author, authorLink } from '../data/author';
import { AuthorService } from '../data/author-service';

/** One table row: the author plus what the template shows about its publications. */
export interface AuthorRow {
  readonly isni: string;
  readonly name: string;
  readonly surname: string;
  readonly email: string;
  readonly publicationCount: number;
  readonly pendingCount: number;
  readonly rejectedCount: number;
  readonly link: string[];
  readonly editLink: string[];
}

const COLUMNS = ['isni', 'name', 'surname', 'email', 'publications', 'actions'];

/** Author table page (smart container). */
@Component({
  selector: 'app-author-list',
  imports: [RouterLink, MatButtonModule, MatIconModule, MatPaginatorModule, MatProgressBarModule, MatTableModule],
  templateUrl: './author-list.html',
  styleUrl: './author-list.css',
  changeDetection: ChangeDetectionStrategy.OnPush
})
export class AuthorList {

  private readonly authorService = inject(AuthorService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly session = inject(AuthSession);

  /** Create, edit and delete: librarians (the service enforces it too). */
  protected readonly editable = computed(() => canEdit(this.session.user()));

  /** The page shown or being loaded; the paginator changes it. */
  protected readonly pageRequest = signal<PageRequest>({ page: 0, size: DEFAULT_PAGE_SIZE });

  /** GET /api/authors, one page, loaded on creation and for every other page; `reload()` after a delete. */
  private readonly authors = rxResource({
    params: () => this.pageRequest(),
    stream: ({ params }) => this.authorService.getAuthors(params)
  });

  /** The last page loaded: stays on screen while another one loads. */
  private readonly lastPage = linkedSignal<Page<Author> | undefined, Page<Author> | undefined>({
    source: () => this.authors.hasValue() ? this.authors.value() : undefined,
    computation: (page, previous) => page ?? previous?.value
  });

  /** The rows, by ISNI (the service's order); empty until the first page is there or when loading failed. */
  protected readonly rows = computed<AuthorRow[]>(() =>
    this.loadFailed() ? [] : (this.lastPage()?.content ?? []).map(toRow));

  /** Number of authors on all pages. */
  protected readonly total = computed(() => this.lastPage()?.totalElements ?? 0);

  protected readonly loading = computed(() => this.authors.isLoading());
  protected readonly loadFailed = computed(() => this.authors.status() === 'error');

  /** ISNI of the author whose delete failed, if any. */
  protected readonly deleteFailed = signal<string | null>(null);

  protected readonly displayedColumns = COLUMNS;
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS;
  protected readonly newLink = authorLink(null).concat('new');

  constructor() {
    // The page is gone (its last author was deleted): go to the last one there is.
    effect(() => {
      const loaded = this.authors.hasValue() ? this.authors.value() : undefined;
      if (loaded && loaded.page > 0 && loaded.content.length === 0) {
        this.pageRequest.set({ page: Math.max(0, loaded.totalPages - 1), size: loaded.size });
      }
    });
  }

  showPage({ pageIndex, pageSize }: PageEvent): void {
    this.pageRequest.set({ page: pageIndex, size: pageSize });
  }

  deleteAuthor(isni: string): void {
    this.deleteFailed.set(null);
    this.authorService.deleteAuthor(isni).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => this.authors.reload(),
      error: () => this.deleteFailed.set(isni)
    });
  }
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
    pendingCount: publications.filter(ref => ref.status === 'PENDING').length,
    rejectedCount: publications.filter(ref => ref.status === 'REJECTED').length,
    link: authorLink(isni),
    editLink: authorLink(isni, 'edit')
  };
}
