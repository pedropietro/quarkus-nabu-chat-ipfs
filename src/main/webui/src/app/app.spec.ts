import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { App } from './app';

describe('App', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('shows the peer id reported by the node', async () => {
    const fixture = TestBed.createComponent(App);
    http.expectOne('/api/node').flush({ peerId: '12D3KooWTest', addresses: ['/ip4/127.0.0.1/tcp/4001'], peers: [] });
    await fixture.whenStable();
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('[data-testid="peer-id"]')?.textContent).toContain('12D3KooWTest');
  });

  it('reports when the node cannot be reached', async () => {
    const fixture = TestBed.createComponent(App);
    http.expectOne('/api/node').flush('down', { status: 503, statusText: 'Service Unavailable' });
    await fixture.whenStable();
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('.error')).toBeTruthy();
  });
});
