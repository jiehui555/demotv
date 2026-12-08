var port = null;
var expect = null;

function connect() {
    var next = browser.runtime.connectNative("browser");
    next.onMessage.addListener(function (message) {
        if (message && typeof message.expect === "number") expect = message.expect;
    });
    next.onDisconnect.addListener(function () {
        if (port === next) port = null;
    });
    port = next;
    return next;
}

browser.runtime.onMessage.addListener(function (message) {
    var payload = { expect: expect };
    if (message && message.ready) payload.ready = true;
    if (message && message.stall) payload.stall = true;
    try {
        (port || connect()).postMessage(payload);
    } catch (e) {
        port = null;
        connect().postMessage(payload);
    }
});

connect();
