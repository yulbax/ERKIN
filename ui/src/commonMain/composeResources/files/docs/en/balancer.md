# Balancer (whole group)

When a group or subscription has several servers, you can run them all at once: open the group's sheet and pick Whole group at the top. ERKIN checks the group's servers once a minute and sends traffic only through those that answer, and the card on the home screen shows how many answer. A server that stops answering is skipped without changing the main server or reconnecting.

How traffic is shared between the servers is set in Settings → Network → Balancer (whole group):

- **By site** (default) — each site always goes through the same server, different sites through different ones. A site sees one IP, so logins, captchas and bot protection are not thrown off. This suits almost every case.
- **Round robin** — each new connection goes to the next server. Load is spread most evenly, but the same site sees different IPs, even within one page. Banks, Google, streaming and services with bot protection may ask you to sign in again or show a captcha.
- **Fastest** — all traffic goes through the server with the lowest delay in the last check. ERKIN moves to another server when the current one stops answering or another is faster by more than 50 ms.
- **In order** — all traffic goes through the first answering server in the group's list, the rest wait as spares. Handy when you have a main server and backups: set the order by dragging with sorting set to Manually.

The mode can be changed while the VPN is connected: the connection is rebuilt by itself.

Apps and rules that have their own server go through it, not through the group.
