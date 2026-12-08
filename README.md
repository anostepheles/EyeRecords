# EyeRecords

Ophthalmology patient records on your Android phone. They back up to your Google Drive automatically, and you can search them on your computer.

**On the phone**
- **Patients**: name, HRN, age, birthdate (age fills in by itself), sex, contact, address, diagnosis and notes. All of them can be edited.
- **Photos**: take them with the camera ("Save + next" for a series) or pick several from the gallery. Tag each one as **Chart / OD / OS / OU / Other** and add a note if you like. Photos are grouped by date, filtered by tag, and open full screen with pinch-to-zoom.
- **Automatic backup**: every change uploads to your Google Drive in the background. If you have no signal, it waits and tries again later.
- **Restore from Drive**: after a reinstall or on a new phone, tap one button.
- **Privacy**: photos stay out of your gallery and screenshots are blocked. Android's own cloud backup is turned off.

**On your computer (desktop viewer)**
- Search as you type, by name, HRN, diagnosis, notes or photo notes. Matches are highlighted.
- Sort patients by recently updated, name, newest added or HRN.
- Each patient's record is shown with their photos grouped by date, with tag filters.
- Open any photo full screen: zoom with the scroll wheel, drag to move, use ← → to browse, and download it.
- Only you can open the viewer. You can bookmark it or embed it in a private Google Site.

Your data is stored in your Google Drive in a folder called **EyeRecords**:
- `EyeRecords Database`: a Google Sheet with a *Patients* tab and a *Photos* tab
- one folder per patient (for example "Juan Dela Cruz - HRN 0012345") holding their photos, named by date and tag

---

## Part 1: Set up the Google script (about 10 minutes, on a computer)

This small script lives in your own Google account. It receives the phone's uploads and serves the desktop viewer.

1. Go to **script.google.com** and sign in with your personal Google account. Click **New project**.
2. Click "Untitled project" at the top and rename it **EyeRecords**.
3. **Code.gs**: delete what's in the editor, then paste in everything from `google-script/Code.gs`.
4. Near the top, on the line starting `const SECRET`, change `CHANGE-THIS-to-your-own-long-password` to your own secret key. Use something long, like `iloilo-eye-records-7Fq92kd`, and keep the quotes around it. Save it in your password manager, because you'll type it into the phone.
5. Click **+** next to "Files", choose **HTML**, and name it `Viewer`. Don't add ".html", Google adds it. Delete what's inside, then paste in everything from `google-script/Viewer.html`.
6. Click 💾 **Save**.
7. **Project Settings** (⚙ on the left): set **Time zone** to *(GMT+08:00) Manila*.
8. Back in the editor, pick **setup** in the function dropdown at the top and click **▶ Run**.
   - Google asks for permission. Click **Review permissions**, choose your account, then **Advanced** → **Go to EyeRecords (unsafe)** → **Allow**. The "unsafe" warning appears because you wrote the script yourself and Google hasn't reviewed it. It only runs in your account.
   - The log shows "Setup complete" and links to the new spreadsheet and folder.
9. **Deploy the sync link (for the phone)**: **Deploy → New deployment** → click ⚙ → **Web app**.
   - Description: `Sync`
   - Execute as: **Me**
   - Who has access: **Anyone**. The phone can't sign in to Google, so it proves itself with your secret key instead.
   - Click **Deploy** and copy the **Web app URL**. This is your **Sync URL**.
10. **Deploy the viewer link (for you)**: **Deploy → New deployment** → ⚙ → **Web app** again.
    - Description: `Viewer`
    - Execute as: **Me**
    - Who has access: **Only myself**
    - Click **Deploy** and copy this URL too. This is your **Viewer URL**. Bookmark it.

> The two links point to the same script. The script only shows records to you while you're signed in. Anyone else who opens either link sees just a short message, and the phone link only accepts uploads that carry your secret key.

## Part 2: Build and install the app

1. On GitHub, create a **Private** repository named `EyeRecords`.
2. Unzip `EyeRecords.zip`. In the repo, click **Add file → Upload files** and drag in everything inside the `EyeRecords` folder (`.github`, `app`, `google-script` and the other files). Then click **Commit changes**.
   - If you can't see the `.github` folder, show hidden files first. On a Mac, press Cmd+Shift+. in Finder.
3. Open the **Actions** tab and wait for the green check (about 5–8 minutes). Open the run, download **EyeRecords-apk**, unzip it, and install `app-release.apk` on your phone.
   - If the build fails (red ✗), open the **Build APK** step, copy the red error lines and send them to Claude.

All APKs are signed with the same key (`app/eyerecords.keystore`), so future updates install over the old app and your data stays. Don't delete that file.

## Part 3: Connect the phone

1. In the app, tap ⚙ → **Automatic Google Drive backup**.
2. Paste the **Sync URL** (from step 9) and your **secret key**, then tap **Connect**.
3. "✓ Everything is backed up" means it works. Changes upload a few seconds after you make them, and the app also checks every 6 hours.
   - Optional: turn on **Upload on Wi-Fi only** to save mobile data.
   - If there's a problem, a red banner appears on the main screen with the reason.

## Part 4: Your desktop viewer and Google Site

**Easiest way:** open your **Viewer URL** on any computer where you're signed in to Google, and bookmark it.

**To put it inside a Google Site:**
1. Go to **sites.google.com** and click **+ Blank site**. Name it, for example, "EyeRecords".
2. On the right, click **Insert → Embed → By URL**, paste your **Viewer URL** and choose **Whole page** → **Insert**. Drag the box's corners so it fills the page.
3. Optionally hide the big page header: hover over it, click **Remove header**, and set the page to full width.
4. Click **Share** (person icon with +). Next to **Published site**, choose **Restricted**, so only people you add can see it. Add no one, so it's only you.
5. Click **Publish**, choose a web address and click **Publish**.

> If the embedded viewer shows a Google error, you're probably signed in to more than one Google account in that browser. Open the Viewer URL directly, or use a browser profile with only your personal account.

The viewer is read-only. Make changes on the phone, and they show up on the computer after a sync. Click ⟳ **Refresh** to load the latest records right away. Don't edit the spreadsheet by hand, because the phone doesn't read changes made there.

---

## Reinstalling or a new phone
1. Install the APK and open ⚙.
2. Enter the same **Sync URL** and **secret key**, then tap **Connect**.
3. The app sees your records in Drive and offers to **Restore** them. Tap Restore to download all patients and photos.

You can also tap **Restore from Drive** at any time. It replaces what's on the phone with what's in Drive.

## Updating the Google script later
If Claude gives you a new `Code.gs` or `Viewer.html`, paste it in and save. Then, for **each** of the two deployments, go to **Deploy → Manage deployments → ✏️ Edit → Version: New version → Deploy**. The URLs stay the same.

## Notes and good practice
- **Security:** the records in your Drive aren't encrypted by the app. They're protected by your Google account, so turn on **2-Step Verification** at myaccount.google.com/security. Never share the Sync URL together with the secret key.
- **Optional extra copy:** ⚙ → *Backup file* saves a single password-protected file of everything, for example on a flash drive.
- **Storage:** photos are about 1–3 MB each. Free Google accounts have 15 GB.
- Patient data counts as sensitive personal information under the **Data Privacy Act (RA 10173)**. Follow your hospital's policy on personal devices and cloud storage.
