(function () {
    if (window.__demotvPlayer) return;
    window.__demotvPlayer = true;
    var reported = false;
    var stalled = false;
    var tracked = null;
    var lastTime = null;
    var lastProgressAt = 0;
    var STALL_MS = 15000;

    function trackFrames(video) {
        if (video === tracked) return;
        tracked = video;
        lastTime = null;
        lastProgressAt = Date.now();
        window.__demotvFrameAt = Date.now();
        if (!video.requestVideoFrameCallback) return;
        function onFrame() {
            window.__demotvFrameAt = Date.now();
            video.requestVideoFrameCallback(onFrame);
        }
        video.requestVideoFrameCallback(onFrame);
    }

    function lastFrameAt() {
        return window.__demotvFrameAt || Date.now();
    }

    function addStyle() {
        if (!document.head || document.getElementById('demotv-player-style')) return;
        var style = document.createElement('style');
        style.id = 'demotv-player-style';
        style.textContent = '#J_prismPlayer { position:fixed !important; top:0 !important; left:0 !important; width:100vw !important; height:100vh !important; z-index:2147483647 !important; background:black; }' +
            '#J_prismPlayer video { width:100% !important; height:100% !important; object-fit:contain !important; }' +
            '#J_prismPlayer .prism-controlbar { display:none !important; }';
        document.head.appendChild(style);
    }

    function tryPlay(video) {
        var playing = video.play();
        if (playing && playing.catch) {
            playing.catch(function () {
                var button = document.querySelector('#J_prismPlayer .prism-big-play-btn, #J_prismPlayer .prism-cover');
                if (button) button.click();
            });
        }
    }

    function viewport() {
        var vv = window.visualViewport;
        return vv ? [vv.width, vv.height] : [innerWidth, innerHeight];
    }

    function fit(player, video) {
        var dims = viewport();
        var style = player.style;
        style.setProperty('width', dims[0] + 'px', 'important');
        style.setProperty('height', dims[1] + 'px', 'important');
        style.setProperty('left', '0px', 'important');
        style.setProperty('top', '0px', 'important');
        video.style.setProperty('width', '100%', 'important');
        video.style.setProperty('height', '100%', 'important');
    }

    function isReady(video) {
        if (video.paused || video.readyState < 2 || !video.videoWidth) return false;
        var dims = viewport();
        var box = video.getBoundingClientRect();
        if (Math.abs(box.left) > 1 || Math.abs(box.top) > 1 ||
            Math.abs(box.width - dims[0]) > 1 || Math.abs(box.height - dims[1]) > 1) return false;
        if (!video.requestVideoFrameCallback) return video.currentTime > 0;
        if (video.demoTvFrameReady === undefined) {
            video.demoTvFrameReady = false;
            video.requestVideoFrameCallback(function () { video.demoTvFrameReady = true; });
        }
        return video.demoTvFrameReady;
    }

    function isolate(player) {
        var el = player;
        while (el && el.parentElement && el.parentElement !== document.body) {
            var parent = el.parentElement;
            for (var i = 0; i < parent.children.length; i++) {
                var child = parent.children[i];
                if (child !== el) child.style.setProperty('visibility', 'hidden', 'important');
            }
            parent.style.setProperty('transform', 'none', 'important');
            parent.style.setProperty('overflow', 'visible', 'important');
            el = parent;
        }
    }

    function reportStall() {
        if (stalled) return;
        stalled = true;
        browser.runtime.sendMessage({ stall: true });
    }

    function checkStall(video) {
        var now = Date.now();
        if (video.currentTime !== lastTime) {
            lastTime = video.currentTime;
            lastProgressAt = now;
        }
        var timeStale = now - lastProgressAt >= STALL_MS;
        var framesStale = video.requestVideoFrameCallback
            ? now - lastFrameAt() >= STALL_MS
            : timeStale;
        if (timeStale && framesStale) reportStall();
    }

    function tick() {
        addStyle();
        var video = document.querySelector('#J_prismPlayer video');
        if (video) {
            var player = video.closest('#J_prismPlayer') || video;
            isolate(player);
            fit(player, video);
            if (!reported && isReady(video)) {
                reported = true;
                browser.runtime.sendMessage({ ready: true });
            }
            if (reported) trackFrames(video);
            if (video.paused) tryPlay(video);
        }
        if (reported && !stalled && video) checkStall(video);
        setTimeout(tick, 200);
    }

    tick();
})();
