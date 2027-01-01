// Site identity and title rules shared by content scripts, the worker and extension pages.
(() => {
  'use strict';
  // These sites change their ending often, so they are recognised by name.
  const FAMILIES = [
    ['crunchyroll', /(^|\.)crunchyroll\.com$/],
    ['hianime', /(^|\.)hianimez?\.[a-z]{2,12}$/],
    ['anikoto', /(^|\.)anikoto(?:tv)?\.[a-z]{2,12}$/]
  ];
  const family = host => FAMILIES.find(([, pattern]) => pattern.test(String(host || '').toLowerCase()))?.[0] || null;
  const bare = host => String(host || '').toLowerCase().replace(/^www\./, '');

  /** example.to → example.bz is the same name; example.to → other.to is not. */
  function sameName(a, b) {
    const left = bare(a), right = bare(b);
    if (!left || !right || left === right) return false;
    if (family(left) || family(right)) return family(left) === family(right);
    const name = host => host.split('.').slice(0, -1).join('.');
    return /[a-z]/.test(name(left)) && name(left) === name(right);
  }

  const key = text => String(text || '').normalize('NFKC').toLowerCase().replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
  const WORDS = {second: 2, third: 3, fourth: 4, fifth: 5, sixth: 6};
  const SEASON = /[\s:,\-–—(\[]*\b(?:season\s*(\d{1,2})|(\d{1,2})(?:st|nd|rd|th)\s+season|(second|third|fourth|fifth|sixth)\s+season)\b[)\]]?/i;

  /** "Jujutsu Kaisen 2nd Season" → {title: "Jujutsu Kaisen", season: 2}; season 0 means not stated. */
  function splitTitle(value) {
    const full = String(value || '').trim();
    let title = full.replace(/\s*[([](?:tv|sub|dub|subbed|dubbed|english dub|uncensored)[)\]]\s*$/i, '');
    let season = 0;
    const found = title.match(SEASON) || title.match(/\s+S(\d{1,2})$/);
    if (found) {
      season = Number(found[1] || found[2]) || WORDS[String(found[3] || '').toLowerCase()] || 0;
      title = title.slice(0, found.index) + ' ' + title.slice(found.index + found[0].length);
    }
    title = title.replace(/\s+/g, ' ').replace(/\s+([:,])/g, '$1').replace(/^[\s:,\-–—]+|[\s:,\-–—]+$/g, '');
    return key(title) ? {title, season} : {title: full, season: 0};
  }

  function label(entry) {
    if (entry.kind === 'movie') return 'Movie';
    const season = Number(entry.season) || 1;
    return (season > 1 || entry.seasonKnown !== false ? `Season ${season} · ` : '') + `Episode ${entry.episode}`;
  }
  globalThis.AniSites = {family, sameName, splitTitle, key, label};
})();
