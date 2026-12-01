// Sonicwave: Jellyfin's Music opens Sonicwave Web (served by this server at /web/sonicwave/) in place of
// Jellyfin's own music pages. Movies, shows and everything else stay Jellyfin's. Added to Jellyfin's web page by
// start.sh.
(function () {
    var sonicwave = new URL('sonicwave/', location.href.split('#')[0]).href;

    // Jellyfin's music library is #/music?topParentId=… (music videos are #/musicvideos and stay Jellyfin's).
    function isMusic(url) {
        var hash = new URL(String(url), location.href).hash;
        return /^#\/music(\?|$)/.test(hash);
    }

    // A Music link or tile: open Sonicwave before Jellyfin's music page shows. (Back then comes back here.)
    document.addEventListener('click', function (e) {
        if (e.button !== 0 || e.ctrlKey || e.metaKey || e.shiftKey || e.altKey) return;
        var a = e.target && e.target.closest ? e.target.closest('a[href]') : null;
        if (a && isMusic(a.href)) {
            e.preventDefault();
            e.stopImmediatePropagation();
            location.assign(sonicwave);
        }
    }, true);

    // Jellyfin's router changes pages with history.pushState, which no browser event reports: catch it there.
    ['pushState', 'replaceState'].forEach(function (name) {
        var original = history[name];
        history[name] = function (state, title, url) {
            if (url != null && isMusic(url)) {
                location.assign(sonicwave);
                return;
            }
            return original.apply(this, arguments);
        };
    });

    // Back or forward onto Music, or a Music address opened directly.
    function check() { if (isMusic(location.href)) location.replace(sonicwave); }
    window.addEventListener('popstate', check);
    window.addEventListener('hashchange', check);
    check();
})();
