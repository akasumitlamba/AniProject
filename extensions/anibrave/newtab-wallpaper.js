// Choose the next local wallpaper before the first page paint.
(() => {
  const wallpapers = [{"name":"Rainy Tokyo","file":"assets/wallpapers/originals-rainy-tokyo.webp","source":"originals/rainy-tokyo.jpg"},{"name":"Bangkok","file":"assets/wallpapers/cities-bangkok.webp","source":"cities/bangkok.jpg"},{"name":"Barcelona","file":"assets/wallpapers/cities-barcelona.webp","source":"cities/barcelona.jpg"},{"name":"Beijing","file":"assets/wallpapers/cities-beijing.webp","source":"cities/beijing.jpg"},{"name":"Berlin","file":"assets/wallpapers/cities-berlin.webp","source":"cities/berlin.jpg"},{"name":"Cairo","file":"assets/wallpapers/cities-cairo.webp","source":"cities/cairo.jpg"},{"name":"Cape Town","file":"assets/wallpapers/cities-cape-town.webp","source":"cities/cape-town.jpg"},{"name":"Delhi","file":"assets/wallpapers/cities-delhi.webp","source":"cities/delhi.jpg"},{"name":"Dubai","file":"assets/wallpapers/cities-dubai.webp","source":"cities/dubai.jpg"},{"name":"Istanbul","file":"assets/wallpapers/cities-istanbul.webp","source":"cities/istanbul.jpg"},{"name":"London","file":"assets/wallpapers/cities-london.webp","source":"cities/london.jpg"},{"name":"Mexico City","file":"assets/wallpapers/cities-mexico-city.webp","source":"cities/mexico-city.jpg"},{"name":"New York","file":"assets/wallpapers/cities-new-york.webp","source":"cities/new-york.jpg"},{"name":"Paris","file":"assets/wallpapers/cities-paris.webp","source":"cities/paris.jpg"},{"name":"Rio De Janeiro","file":"assets/wallpapers/cities-rio-de-janeiro.webp","source":"cities/rio-de-janeiro.jpg"},{"name":"Rome","file":"assets/wallpapers/cities-rome.webp","source":"cities/rome.jpg"},{"name":"Seoul","file":"assets/wallpapers/cities-seoul.webp","source":"cities/seoul.jpg"},{"name":"Singapore","file":"assets/wallpapers/cities-singapore.webp","source":"cities/singapore.jpg"},{"name":"Sydney","file":"assets/wallpapers/cities-sydney.webp","source":"cities/sydney.jpg"},{"name":"Tokyo","file":"assets/wallpapers/cities-tokyo.webp","source":"cities/tokyo.jpg"},{"name":"Toronto","file":"assets/wallpapers/cities-toronto.webp","source":"cities/toronto.jpg"},{"name":"Amber Acacia","file":"assets/wallpapers/collection-amber-acacia.webp","source":"collection/amber-acacia.jpg"},{"name":"Arctic Ice","file":"assets/wallpapers/collection-arctic-ice.webp","source":"collection/arctic-ice.jpg"},{"name":"Basalt And Mist","file":"assets/wallpapers/collection-basalt-and-mist.webp","source":"collection/basalt-and-mist.jpg"},{"name":"Blue Hour Lake","file":"assets/wallpapers/collection-blue-hour-lake.webp","source":"collection/blue-hour-lake.jpg"},{"name":"Cobalt Kelp","file":"assets/wallpapers/collection-cobalt-kelp.webp","source":"collection/cobalt-kelp.jpg"},{"name":"Copper Patina","file":"assets/wallpapers/collection-copper-patina.webp","source":"collection/copper-patina.jpg"},{"name":"Glacier Pass","file":"assets/wallpapers/collection-glacier-pass.webp","source":"collection/glacier-pass.jpg"},{"name":"Ink Bloom","file":"assets/wallpapers/collection-ink-bloom.webp","source":"collection/ink-bloom.jpg"},{"name":"Lavender Lake","file":"assets/wallpapers/collection-lavender-lake.webp","source":"collection/lavender-lake.jpg"},{"name":"Moss Stone","file":"assets/wallpapers/collection-moss-stone.webp","source":"collection/moss-stone.jpg"},{"name":"Olive Linen","file":"assets/wallpapers/collection-olive-linen.webp","source":"collection/olive-linen.jpg"},{"name":"Orange Peel Sunrise","file":"assets/wallpapers/collection-orange-peel-sunrise.webp","source":"collection/orange-peel-sunrise.jpg"},{"name":"Paper Folds","file":"assets/wallpapers/collection-paper-folds.webp","source":"collection/paper-folds.jpg"},{"name":"Plum Ceramic","file":"assets/wallpapers/collection-plum-ceramic.webp","source":"collection/plum-ceramic.jpg"},{"name":"Rain On Slate","file":"assets/wallpapers/collection-rain-on-slate.webp","source":"collection/rain-on-slate.jpg"},{"name":"Red Moon Fog","file":"assets/wallpapers/collection-red-moon-fog.webp","source":"collection/red-moon-fog.jpg"},{"name":"Sandstone Arch","file":"assets/wallpapers/collection-sandstone-arch.webp","source":"collection/sandstone-arch.jpg"},{"name":"Silver Cloudbank","file":"assets/wallpapers/collection-silver-cloudbank.webp","source":"collection/silver-cloudbank.jpg"},{"name":"Storm Over Grass","file":"assets/wallpapers/collection-storm-over-grass.webp","source":"collection/storm-over-grass.jpg"},{"name":"Terrace Rain","file":"assets/wallpapers/collection-terrace-rain.webp","source":"collection/terrace-rain.jpg"},{"name":"Jaipur","file":"assets/wallpapers/india-jaipur.webp","source":"india/jaipur.jpg"},{"name":"Kerala Backwaters","file":"assets/wallpapers/india-kerala-backwaters.webp","source":"india/kerala-backwaters.jpg"},{"name":"Ladakh","file":"assets/wallpapers/india-ladakh.webp","source":"india/ladakh.jpg"},{"name":"Meghalaya","file":"assets/wallpapers/india-meghalaya.webp","source":"india/meghalaya.jpg"},{"name":"Mumbai","file":"assets/wallpapers/india-mumbai.webp","source":"india/mumbai.jpg"},{"name":"Varanasi","file":"assets/wallpapers/india-varanasi.webp","source":"india/varanasi.jpg"},{"name":"Alpine Air","file":"assets/wallpapers/originals-alpine-air.webp","source":"originals/alpine-air.jpg"},{"name":"Ember Dunes","file":"assets/wallpapers/originals-ember-dunes.webp","source":"originals/ember-dunes.jpg"},{"name":"Frosted Pearl","file":"assets/wallpapers/originals-frosted-pearl.webp","source":"originals/frosted-pearl.jpg"},{"name":"Indigo Orbit","file":"assets/wallpapers/originals-indigo-orbit.webp","source":"originals/indigo-orbit.jpg"},{"name":"Jade Fog","file":"assets/wallpapers/originals-jade-fog.webp","source":"originals/jade-fog.jpg"},{"name":"Midnight Glass","file":"assets/wallpapers/originals-midnight-glass.webp","source":"originals/midnight-glass.jpg"},{"name":"Moonlit Coast","file":"assets/wallpapers/originals-moonlit-coast.webp","source":"originals/moonlit-coast.jpg"},{"name":"Sakura Haze","file":"assets/wallpapers/originals-sakura-haze.webp","source":"originals/sakura-haze.jpg"},{"name":"Violet Silk","file":"assets/wallpapers/originals-violet-silk.webp","source":"originals/violet-silk.jpg"}];
  // Mode: '' every tab, 'daily', 'keep' (index stays), 'own' (saved picture).
  const read = key => { try { return localStorage.getItem(key) || ''; } catch { return ''; } };
  const write = (key, value) => { try { localStorage.setItem(key, value); return true; } catch { return false; } };
  const wrap = value => ((value % wallpapers.length) + wallpapers.length) % wallpapers.length;
  const root = document.documentElement;
  function show(index) {
    const current = wallpapers[index];
    root.style.setProperty('--wallpaper-image', `url("${current.file}")`);
    root.dataset.wallpaperName = current.name;
    root.dataset.wallpaperSource = current.source;
  }
  function showOwn(picture) {
    root.style.setProperty('--wallpaper-image', `url("${picture}")`);
    root.dataset.wallpaperName = 'Your picture';
    root.dataset.wallpaperSource = '';
  }
  const mode = read('anibraveWallpaperMode'), own = read('anibraveWallpaperOwn');
  let index = wrap(Number(read('anibraveWallpaperIndex')) || 0);
  if (mode === 'own' && own.startsWith('data:image/webp;base64,')) showOwn(own);
  else if (mode === 'keep' || mode === 'daily') {
    index = wrap(Number(read('anibraveWallpaperShown')) || 0);
    if (mode === 'daily') {
      const today = new Date().toDateString();
      if (read('anibraveWallpaperDay') !== today) { index = wrap(index + 1); write('anibraveWallpaperDay', today); write('anibraveWallpaperShown', String(index)); }
    }
    show(index);
  } else {
    show(index);
    write('anibraveWallpaperIndex', String(wrap(index + 1)));
    write('anibraveWallpaperShown', String(index));
  }
  globalThis.AniWallpaper = {
    list: wallpapers,
    mode: () => read('anibraveWallpaperMode'),
    setMode(next) {
      if (next === 'daily') write('anibraveWallpaperDay', new Date().toDateString());
      write('anibraveWallpaperMode', next);
    },
    pick(next) { index = wrap(next); write('anibraveWallpaperShown', String(index)); write('anibraveWallpaperIndex', String(wrap(index + 1))); show(index); },
    next() { this.pick(index + 1); },
    useOwn(picture) { if (!write('anibraveWallpaperOwn', picture)) return false; write('anibraveWallpaperMode', 'own'); showOwn(picture); return true; }
  };
})();
