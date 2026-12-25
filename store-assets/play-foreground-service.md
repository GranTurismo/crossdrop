# Google Play: foreground service declaration (connected device)

Needed with the first release that has `FOREGROUND_SERVICE_CONNECTED_DEVICE` (0.16.0). Play Console → App content → Foreground
service permissions; the form appears once a bundle with the permission has been uploaded in the Console.

- **Type:** Connected device. **Use case:** "Continuous Data Transfer to an External Device".
- **Video:** `crossdrop-play-service-demo.mp4` (68 s, untracked in `promo/`): pairing inside the app, the choice, the notification, a photo
  arriving on the computer, and switching it off. Google wants the pairing in the app and the device interaction, not system settings.

**What the app does with it**

> CrossDrop sends new photos from the phone to the person's own computer over the local Wi-Fi. The person pairs the phone with the
> computer inside the app (both screens show the same 6-digit code) and then chooses what goes by itself: new photos, only screenshots
> or everything. Only then does the service start. It notices each new photo and sends it to that computer over a network connection.
> While it runs, its notification says "New photos go to (computer name)". It stops when the person chooses "Nothing" or unpairs the
> computer. The service is only used on phones that hold back the background work of closed apps (Honor, Huawei). On all other phones
> CrossDrop uses a scheduled job and never starts this service. Photos go straight to the computer, never to a server.

**If the system defers it**

> New photos don't reach the computer when the person expects them. On these phones a scheduled job was held for minutes, or until the
> app was opened again, so the feature the person turned on did not work.

**If the system interrupts it**

> The photo being sent stops halfway and new photos wait on the phone. Nothing is lost: they are sent when the service runs again or
> CrossDrop is opened. Until then the person's computer is missing their newest photos.
