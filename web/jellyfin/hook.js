// Sonicwave: Jellyfin's Music opens Sonicwave Web (served by this server at /web/sonicwave/) in place of
// Jellyfin's own music pages. Movies, shows and everything else stay Jellyfin's. Added to Jellyfin's web page by
// start.sh.
(function () {
    function check() {
        // Jellyfin's music library is #/music?topParentId=… (music videos are #/musicvideos and stay).
        if (/^#\/music(\?|$)/.test(location.hash)) {
            // replace: Back from Sonicwave goes to the page before Music, not to Music and here again.
            location.replace(new URL('sonicwave/', location.href.split('#')[0]).href);
        }
    }
    window.addEventListener('hashchange', check);
    check();
})();
