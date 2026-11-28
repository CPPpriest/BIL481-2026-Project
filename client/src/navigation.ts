import { useCallback, useEffect, useState } from 'react';

/** The screens after login. The address shows the screen: #/library or #/store. */
export type Page = 'library' | 'store';

const PAGES: Page[] = ['library', 'store'];

function pageFromHash(): Page {
  const name = window.location.hash.replace(/^#\/?/, '');
  return (PAGES as string[]).includes(name) ? (name as Page) : 'library';
}

/** The current screen and a function to open another one (the browser's back button works too). */
export function usePage(): [Page, (page: Page) => void] {
  const [page, setPage] = useState<Page>(pageFromHash);

  useEffect(() => {
    const onChange = () => setPage(pageFromHash());
    window.addEventListener('hashchange', onChange);
    return () => window.removeEventListener('hashchange', onChange);
  }, []);

  const navigate = useCallback((next: Page) => {
    window.location.hash = `/${next}`;
  }, []);

  return [page, navigate];
}
