var port = null;

browser.runtime.onMessage.addListener(function (message) {
    if (!port) port = browser.runtime.connectNative("browser");
    port.postMessage(message);
});
