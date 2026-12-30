import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';

import { Author } from '../data/author';
import { AuthorDetail } from './author-detail';

import { AuthSession, AuthUser, StaticSession } from '../../../shared';

const LIBRARIAN: AuthUser = { name: 'Libby', librarian: true };
const ISNI = '0000000121000032';

describe('AuthorDetail', () => {
  /** Who is signed in: a librarian unless a test says otherwise. */
  let user: AuthUser | null = LIBRARIAN;
  let component: AuthorDetail;
  let fixture: ComponentFixture<AuthorDetail>;
  let httpMock: HttpTestingController;

  const author: Author = {
    isni: ISNI, name: 'Jane', surname: 'Doe', email: 'jane@test.com',
    publications: [
      { isbn: 'isbn-1', title: 'First book', releaseDate: '01.07.2016', status: 'CONFIRMED' },
      // stored before the copy of the details existed
      { isbn: 'isbn-7', title: null, status: 'PENDING' }
    ]
  };

  const element = () => fixture.nativeElement as HTMLElement;
  const text = () => element().textContent!;

  /** Creates the page for `/authors/<ISNI>`; the resource starts on the first change detection. */
  async function setup(answer: (author: ReturnType<HttpTestingController['expectOne']>) => void): Promise<void> {
    TestBed.configureTestingModule({
      imports: [AuthorDetail],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), { provide: AuthSession, useValue: new StaticSession(user) }]
    });
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AuthorDetail);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('isni', ISNI);
    fixture.detectChanges();
    answer(httpMock.expectOne(`/api/authors/${ISNI}`));
    await fixture.whenStable();
  }

  afterEach(() => {
    httpMock.verify();
    user = LIBRARIAN;
  });

  it('should show a rejected publication without a link to its page', async () => {
    await setup(req => req.flush({ ...author, publications: [{ isbn: 'isbn-9', title: 'Ninth', status: 'REJECTED' }] }));
    expect(element().querySelector('.references .status-rejected')?.textContent).toBe('rejected');
    expect(element().querySelector('.references')?.textContent).toContain('Ninth');
    expect(element().querySelector('.references a')).toBeNull();
    expect(text()).not.toContain('Pending links');
  });

  describe('with an author', () => {
    beforeEach(() => setup(req => req.flush(author)));

    it('should show the author fields', () => {
      expect(element().querySelector('h1')?.textContent).toContain('Jane Doe');
      expect(text()).toContain('jane@test.com');
    });

    it('should show the ISNI', () => {
      expect(text()).toContain(ISNI);
    });

    it('should list the publications with title, status and link, unknown titles by ISBN', () => {
      expect(component.publicationItems()).toEqual([
        expect.objectContaining({
          isbn: 'isbn-1', label: 'First book', releaseDate: '01.07.2016', status: 'CONFIRMED', link: ['/', 'publications', 'isbn-1']
        }),
        expect.objectContaining({ isbn: 'isbn-7', label: 'Publication isbn-7', releaseDate: null, status: 'PENDING' })
      ]);
      expect(text()).toContain('01.07.2016');
      const links = Array.from(element().querySelectorAll('.references a')).map(a => a.getAttribute('href'));
      expect(links).toEqual(['/publications/isbn-1', '/publications/isbn-7']);
      expect(text()).toContain('pending');
    });

    it('Refresh should reload the author while links are pending', async () => {
      expect(text()).toContain('Pending links are confirmed asynchronously');
      component.refresh();
      TestBed.tick();
      httpMock.expectOne(`/api/authors/${ISNI}`).flush({ ...author, publications: [{ isbn: 'isbn-7', title: 'Seventh', status: 'CONFIRMED' }] });
      await fixture.whenStable();
      expect(text()).not.toContain('Pending links');
    });

    it('should link to the edit page', () => {
      expect(element().querySelector(`a[href="/authors/${ISNI}/edit"]`)).not.toBeNull();
    });

    it('deleteAuthor should delete and go to the list', async () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      component.deleteAuthor();
      httpMock.expectOne(`/api/admin/authors/${ISNI}`).flush(true);
      expect(navigate).toHaveBeenCalledWith(['/', 'authors']);
    });

    it('should say when the delete fails', async () => {
      component.deleteAuthor();
      httpMock.expectOne(`/api/admin/authors/${ISNI}`).flush(null, { status: 500, statusText: 'Server Error' });
      await fixture.whenStable();
      expect(text()).toContain('The author could not be deleted.');
    });
  });

  it('should say when the author does not exist', async () => {
    await setup(req => req.flush(null, { status: 404, statusText: 'Not Found' }));
    expect(text()).toContain(`Author ${ISNI} does not exist.`);
    expect(element().querySelector(`a[href="/authors/${ISNI}/edit"]`)).toBeNull();
  });

  it('should say when the author cannot be loaded', async () => {
    await setup(req => req.flush(null, { status: 500, statusText: 'Server Error' }));
    expect(text()).toContain('The author could not be loaded.');
  });

  it('should offer no edit or delete to a user who is not a librarian', async () => {
    user = { name: 'Ada', librarian: false };
    await setup(req => req.flush(author));
    expect(element().querySelector(`a[href="/authors/${ISNI}/edit"]`)).toBeNull();
    expect(text()).not.toContain('Delete');
  });

});
