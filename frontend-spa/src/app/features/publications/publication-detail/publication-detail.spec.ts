import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';

import { Publication } from '../data/publication';
import { PublicationDetail } from './publication-detail';

import { AuthSession, AuthUser, StaticSession } from '../../../shared';


const LIBRARIAN: AuthUser = { name: 'Libby', librarian: true };
const FIRST = '0000000121000016';
const SECOND = '0000000121000999';

describe('PublicationDetail', () => {
  /** Who is signed in: a librarian unless a test says otherwise. */
  let user: AuthUser | null = LIBRARIAN;
  let component: PublicationDetail;
  let fixture: ComponentFixture<PublicationDetail>;
  let httpMock: HttpTestingController;

  const publication: Publication = {
    isbn: 'isbn3', title: 'Jane Doe', description: 'About', releaseDate: '01.02.2013', type: null,
    authors: [
      { isni: FIRST, name: 'First', surname: 'Author', email: 'first@test.com', status: 'CONFIRMED' },
      // stored before the copy of the details existed
      { isni: SECOND, name: null, surname: null, email: null, status: 'PENDING' }
    ]
  };

  const element = () => fixture.nativeElement as HTMLElement;
  const text = () => element().textContent!;

  /** Creates the page for `/publications/isbn3`; both resources start on the first change detection. */
  async function setup(answer: (publication: ReturnType<HttpTestingController['expectOne']>) => void): Promise<void> {
    TestBed.configureTestingModule({
      imports: [PublicationDetail],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), { provide: AuthSession, useValue: new StaticSession(user) }]
    });
    httpMock = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(PublicationDetail);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('isbn', 'isbn3');
    fixture.detectChanges();
    answer(httpMock.expectOne('/api/books/isbn3'));
    await fixture.whenStable();
  }

  afterEach(() => {
    httpMock.verify();
    user = LIBRARIAN;
  });

  it('should show a rejected author without a link to its page', async () => {
    await setup(req => req.flush({ ...publication, authors: [{ isni: SECOND, name: 'Second', surname: 'S', email: 's@test.com', status: 'REJECTED' }] }));
    expect(element().querySelector('.references .status-rejected')?.textContent).toBe('rejected');
    expect(element().querySelector('.references')?.textContent).toContain('Second S');
    expect(element().querySelector('.references a')).toBeNull();
    expect(text()).not.toContain('Pending links');
  });

  describe('with a publication', () => {
    beforeEach(() => setup(req => req.flush(publication)));

    it('should show the publication fields', () => {
      expect(element().querySelector('h1')?.textContent).toContain('Jane Doe');
      expect(text()).toContain('isbn3');
    });

    it('should list the authors with name, status and link, unknown names by ISNI', () => {
      expect(component.authorItems()).toEqual([
        expect.objectContaining({ isni: FIRST, label: 'First Author', status: 'CONFIRMED', link: ['/', 'authors', FIRST] }),
        expect.objectContaining({ isni: SECOND, label: `Author ${SECOND}`, status: 'PENDING' })
      ]);
      const links = Array.from(element().querySelectorAll('.references a')).map(a => a.getAttribute('href'));
      expect(links).toEqual([`/authors/${FIRST}`, `/authors/${SECOND}`]);
      expect(text()).toContain('pending');
    });

    it('Refresh should reload the publication while links are pending', async () => {
      expect(text()).toContain('Pending links are confirmed asynchronously');
      component.refresh();
      TestBed.tick();
      httpMock.expectOne('/api/books/isbn3').flush({ ...publication, authors: [{ isni: SECOND, name: 'Second', surname: 'S', email: 's@test.com', status: 'CONFIRMED' }] });
      await fixture.whenStable();
      expect(text()).not.toContain('Pending links');
    });

    it('should link to the edit page', () => {
      expect(element().querySelector('a[href="/publications/isbn3/edit"]')).not.toBeNull();
    });

    it('deletePublication should delete and go to the list', async () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      component.deletePublication();
      httpMock.expectOne('/api/admin/books/isbn3').flush(true);
      expect(navigate).toHaveBeenCalledWith(['/', 'publications']);
    });

    it('should say when the delete fails', async () => {
      component.deletePublication();
      httpMock.expectOne('/api/admin/books/isbn3').flush(null, { status: 500, statusText: 'Server Error' });
      await fixture.whenStable();
      expect(text()).toContain('The publication could not be deleted.');
    });
  });

  it('should say when the publication does not exist', async () => {
    await setup(req => req.flush(null, { status: 404, statusText: 'Not Found' }));
    expect(text()).toContain('Publication isbn3 does not exist.');
    expect(element().querySelector('a[href="/publications/isbn3/edit"]')).toBeNull();
  });

  it('should say when the publication cannot be loaded', async () => {
    await setup(req => req.flush(null, { status: 500, statusText: 'Server Error' }));
    expect(text()).toContain('The publication could not be loaded.');
  });

  it('should offer no edit or delete to a user who is not a librarian', async () => {
    user = { name: 'Ada', librarian: false };
    await setup(req => req.flush(publication));
    expect(element().querySelector('a[href="/publications/isbn3/edit"]')).toBeNull();
    expect(text()).not.toContain('Delete');
  });

});
