// ClassHub service worker — push notifications when the app is closed.
// Registered with scope /ClassHub/ (relative "sw.js" from index.html), so all
// URLs here are resolved against self.registration.scope.

const DEFAULT_VIBRATE = [300, 140, 300, 140, 450];

function appUrl(value) {
  if (!value || value === "/") return self.registration.scope;
  try { return new URL(value, self.registration.scope).href; }
  catch { return self.registration.scope; }
}

self.addEventListener("push", event => {
  let title = "ClassHub";
  let body = "You have a new update.";
  let tag = "classhub-push";
  let icon = "";
  let url = self.registration.scope;
  let vibrate = DEFAULT_VIBRATE;

  if (event.data) {
    try {
      const json = event.data.json() || {};
      title = json.title || title;
      body = json.body || body;
      tag = json.tag || tag;
      icon = json.icon ? appUrl(json.icon) : icon;
      url = appUrl(json.url);
      if (Array.isArray(json.vibrate) && json.vibrate.length) vibrate = json.vibrate;
    } catch {
      body = event.data.text() || body;
    }
  }

  const options = {
    body,
    tag,
    renotify: true,
    requireInteraction: false,
    /* Android uses this pattern even when the ringer is silent. DND can still
       suppress it unless the user allows ClassHub notifications through DND. */
    vibrate,
    silent: false,
    data: { url }
  };
  if (icon) options.icon = icon;

  event.waitUntil(self.registration.showNotification(title, options));
});

self.addEventListener("notificationclick", event => {
  event.notification.close();
  const targetUrl = (event.notification.data && event.notification.data.url) || self.registration.scope;

  event.waitUntil((async () => {
    const clients = await self.clients.matchAll({ type: "window", includeUncontrolled: true });
    for (const client of clients) {
      if (client.url.startsWith(self.registration.scope)) {
        await client.focus();
        if ("postMessage" in client) {
          client.postMessage({ type: "classhub-open", url: targetUrl });
        }
        return;
      }
    }
    if (self.clients.openWindow) await self.clients.openWindow(targetUrl);
  })());
});
