import { useEffect, useState } from 'react';
import PublicEventPage from './PublicEventPage';

function readSlugFromPathname(): string {
  if (typeof window === 'undefined') {
    return '';
  }
  const segments = window.location.pathname.split('/').filter(Boolean);
  if (segments[0] !== 'e' || !segments[1]) {
    return '';
  }
  try {
    return decodeURIComponent(segments[1]);
  } catch {
    return segments[1];
  }
}

/**
 * Renders the public event page for any `/e/<slug>` URL. The static shell is
 * served by the Netlify rewrite so new events work without a rebuild (P1.14).
 */
export default function RuntimeEventPage() {
  const [slug, setSlug] = useState(readSlugFromPathname);

  useEffect(() => {
    setSlug(readSlugFromPathname());
  }, []);

  if (!slug) {
    return (
      <p className="px-4 py-10 text-center text-sm text-slate-600">
        Evento não encontrado.
      </p>
    );
  }

  return <PublicEventPage slug={slug} />;
}
