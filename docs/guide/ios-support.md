# iPhone and iPad app help

The app is in development. It connects to your Hito server and does not keep a music library on your iPhone or iPad.

## Connect to your server

1. Connect your iPhone or iPad to the same home network as your server, or to the VPN that reaches it.
2. In Hito, select **Connect to a server**. Enter the same address you use to open Hito in a browser, including its port if it has one. You can leave off `https://` or `http://`. Without a scheme, Hito tries HTTPS first.
3. If Hito says **This connection is not encrypted**, the server is using HTTP. Your password and session are not protected in transit on that connection. Continue only if you understand and trust the network, such as your own secured home network or VPN.

If Hito cannot connect, check that the server is running and that its address opens in Safari on your iPhone or iPad. Check the hostname, port and VPN connection. If Safari works but Hito reports that the certificate can't be checked, ask the server operator to configure a certificate trusted by iOS. Hito will not send your password to a server with an untrusted certificate.

If the server asks you to **Set up Hito**, it has no accounts yet. The first account becomes its administrator. Otherwise, sign in with your account. Hito has no password reset email. If you forgot your password, ask whoever runs your server for help.

## Password and PIN

Your password signs you in. A PIN only unlocks this device after Hito locks. It does not replace your password. A PIN has 4 to 8 digits. After five wrong attempts, Hito signs this device out and asks for your password.

If a PIN unlock cannot restore your account, sign in again with your username and password. If you forgot the password, contact your server operator.

## Playback

Hito plays through your server. Keep your iPhone or iPad connected to the server's network or VPN. If a source fails, Hito tries the next source in **Settings → Playback → Source order** when **Try the next source if one fails** is on. A track marked **No source** has no source ready to play. Some tracks need a connected plugin that can search or provide audio.

If **Buffering…** appears, Hito tries to reopen the stream, then move to another source if needed. If Hito says it can't reach your server, check the network, VPN and server before trying again.

## Plugins

Plugins are optional services. Your server administrator must offer a plugin before it appears as available. To connect one for your account, open **Plugins**, choose a service under **Available on this server**, and review its capabilities before connecting. Some plugins need a token or sign-in with their own service. See the [plugin guide](plugins.md) for details.

If a plugin is unavailable, out of date, or asks you to sign in again, open its page in **Plugins** and follow the status or action shown there. Ask your server operator about plugins they run. For a plugin service or its credentials, contact whoever runs that plugin.

## Privacy and account deletion

Your server operator controls the server and its backups. Plugin operators may receive requests sent to their services. Read the [iOS privacy policy](ios-privacy.md) to learn what the app stores and what it sends to plugins or other services.

On supported servers, **Settings → Profile → Delete my account** asks for your current password and username, removes your account data from the active server database, and signs its sessions out. An administrator must confirm that they understand the effect before deleting their account. If they are the last administrator, the server stays configured with setup closed, so nobody can manage it until its owner runs the [recovery command](../self-hosting/operations.md#recover-administrator-access). Other accounts and shared music remain. Older servers may reject this request. Update the server first. Signing out alone does not delete your account. Server backups may keep data until they expire.

## Report an app problem

For private app support, email [hireme@acidineydias.dev](mailto:hireme@acidineydias.dev). You can also report non-sensitive bugs or suggest improvements in the public [Hito project issues](https://github.com/acidiney/hitoapp/issues).

Include your iOS version, the screen you were on, the error text and the steps that led to the problem. Keep passwords, PINs, session tokens, plugin credentials, private server addresses, listening history and media files out of both email and public reports. Redact private details from screenshots and logs before sharing them.

For account access, server setup, or server data questions, contact the person who operates your server.
