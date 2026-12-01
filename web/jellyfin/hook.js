// Sonicwave: Jellyfin's Music opens Sonicwave Web (served by this server at /web/sonicwave/) in place of
// Jellyfin's own music pages. Movies, shows and everything else stay Jellyfin's. Added to Jellyfin's web page by
// start.sh.
(function () {
    // Sonicwave Web needs WebAssembly with garbage collection (Chrome/Edge 119+, Firefox 120+, Safari 18.2+). On an
    // older browser or app, Music stays Jellyfin's own. (The bytes: a module declaring one GC struct type.)
    try {
        if (!WebAssembly.validate(new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 5, 1, 95, 1, 120, 0]))) return;
    } catch (e) { return; }

    // TVs keep Jellyfin's Music for now: Sonicwave's remote-control navigation has no visible focus yet. (Jellyfin's
    // page marks its TV layout with layout-tv; the TV apps' browsers say so in their user agent.)
    function isTv() {
        return document.documentElement.classList.contains('layout-tv') ||
            /Web0S|webOS|Tizen|SMART-TV|SmartTV|HbbTV|AFT[A-Z]|CrKey|Android TV|GoogleTV|BRAVIA|Roku|PlayStation|Xbox/i.test(navigator.userAgent);
    }
    if (isTv()) return;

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
        if (a && isMusic(a.href) && !isTv()) {
            e.preventDefault();
            e.stopImmediatePropagation();
            location.assign(sonicwave);
        }
    }, true);

    // Jellyfin's router changes pages with history.pushState, which no browser event reports: catch it there.
    ['pushState', 'replaceState'].forEach(function (name) {
        var original = history[name];
        history[name] = function (state, title, url) {
            if (url != null && isMusic(url) && !isTv()) {
                location.assign(sonicwave);
                return;
            }
            return original.apply(this, arguments);
        };
    });

    // Back or forward onto Music, or a Music address opened directly.
    function check() { if (isMusic(location.href) && !isTv()) location.replace(sonicwave); }
    window.addEventListener('popstate', check);
    window.addEventListener('hashchange', check);
    check();
})();
