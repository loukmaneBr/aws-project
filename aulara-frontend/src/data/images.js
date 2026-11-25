/** Unsplash photo helper. Every id below was checked to resolve and to show an education scene. */
export const unsplash = (id, width = 800, height) =>
  `https://images.unsplash.com/photo-${id}?auto=format&fit=crop&w=${width}${height ? `&h=${height}` : ''}&q=75`;

/**
 * Re-crops an Unsplash URL made by `unsplash()` (e.g. a school's 900×600 card cover) to another size, so a
 * large panel gets a sharp photo. Any other URL — a custom cover a school pasted in — is returned unchanged.
 */
export function resizeUnsplash(url, width, height) {
  try {
    const next = new URL(url);
    if (next.hostname !== 'images.unsplash.com') return url;
    next.searchParams.set('w', String(width));
    if (height) next.searchParams.set('h', String(height));
    else next.searchParams.delete('h');
    return next.toString();
  } catch {
    return url;
  }
}

export const PHOTOS = {
  hero: '1782486733735-98f26e3a29fc', // modern multi-level library interior
  about: '1577896851231-70ef18881754', // teacher at the board, hands up
  campus: '1562774053-701939374585', // brick school building
  studyGroup: '1523240795612-9a054b0db644',
  classroom: '1509062522246-3755977927d7',
  worksheets: '1588072432836-e10032774350',
  loveToLearn: '1546410531-bb4caa6b424d',
  science: '1509869175650-a1d97972541a',
  chalkboard: '1511629091441-ee46146481b6',
  writing: '1529390079861-591de354faf5',
  emptyClass: '1580582932707-520aed937b7b',
  alphabet: '1503676260728-1c00da094a0b',
  backpack: '1503676382389-4809596d5290',
  homework: '1560785496-3c9d27877182',
  books: '1516979187457-637abb4f9353',
  laptop: '1610484826967-09c5720778c7',
};

/** Extra photos rotated through school galleries. */
export const GALLERY_POOL = ['alphabet', 'backpack', 'homework', 'books', 'studyGroup', 'chalkboard', 'writing', 'worksheets'];
