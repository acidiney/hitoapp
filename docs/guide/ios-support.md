# iPhone app help

This page is for people trying a development build of the iPhone app. The app is in development and is not in the App Store. It connects to a Hito server; it does not keep a music library on the phone.

## Connect to your server

1. Make sure the iPhone is on the same home network as your server, or connected to the VPN that reaches it.
2. In Hito, select **Connect to a server**. Enter the same address you use to open Hito in a browser, including its port if it has one. You can leave off `https://` or `http://`; without a scheme, Hito tries HTTPS first.
3. If Hito says **This connection is not encrypted**, the server is using HTTP. Your password and session are not protected in transit on that connection. Continue only if you understand and trust the network, such as your own secured home network or VPN.

If Hito cannot connect, check that the server is running and that its address opens in Safari on this iPhone. Check the hostname, port and VPN connection. If Safari works but Hito reports that the certificate can't be checked, ask the server operator to configure a certificate trusted by iOS. Hito will not send your password to a server with an untrusted certificate.

If the server asks you to **Set up Hito**, it has no accounts yet; the first account becomes its administrator. Otherwise, sign in with your account. Hito has no password reset email. If you forgot your password, ask whoever runs your server for help.

## Password and PIN

Your password signs you in. A PIN only unlocks this iPhone after Hito locks; it does not replace your password. The PIN is 4 to 8 digits. After five wrong PIN attempts, Hito signs this device out and asks for your password.

If a PIN unlock cannot restore your account, sign in again with your username and password. If you forgot the password, contact your server operator.

## Playback

Hito plays through your server. Keep the iPhone connected to the server's network or VPN. If one source fails, Hito tries the next source in **Settings → Playback → Source order** when that option is enabled. A track marked **No source** has no source ready to play; some tracks need a connected plugin that can search or provide audio.

If **Buffering…** appears, Hito tries to reopen the stream and then move to another source if needed. If Hito says it can't reach your server, check the network, VPN and server before trying again. Physical iPhone lock-screen playback controls have not yet been qualified on a device.

## Plugins

Plugins are optional services. Your server administrator must offer a plugin before it appears as available. To connect one for your account, open the **Plugins** tab, choose a service under **Available on this server**, and review what it can do before connecting. Some plugins need a token or a sign-in with their own service. See the [plugin guide](plugins.md) for capability and credential details.

If a plugin is unavailable, old or asks you to sign in again, open its page in **Plugins** and follow the status or action shown there. The server operator can help with plugins they run; a plugin's operator can help with its service or credentials.

## Privacy and account deletion

Your server operator controls the server and its backups. Plugin operators may receive requests sent to their services. Read the [iOS privacy policy](ios-privacy.md) to learn what the app stores and what can be sent to plugins or other services.

On supported servers, **Settings → Profile → Delete my account** removes your account data from the active server database and signs its sessions out. It asks for your current password and username. The server's only administrator cannot delete their account while no other administrator exists. Signing out alone does not delete your account. The server operator's backups may retain data until they expire.

## Report an app problem

For a non-sensitive bug report or suggestion, use the public [Hito project issues](https://github.com/acidiney/hitoapp/issues). Include the iOS version, whether you were on Wi-Fi or VPN, the app screen, and the error text. Steps to reproduce help.

Issues are public. Do not include passwords, PINs, session tokens, plugin tokens, private server addresses or hostnames, listening history, media files, or screenshots and logs that expose them. Redact those details before sharing. For account access, server setup or server data questions, contact the person who operates your server instead of posting private details publicly.
