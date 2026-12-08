/**
 * EyeRecords – Google Drive sync + desktop viewer
 * ------------------------------------------------
 * Paste this into a new Apps Script project (script.google.com), together with Viewer.html.
 * 1. Change SECRET below to your own long password (you'll type the same one in the phone app).
 * 2. Choose "setup" in the toolbar and click Run once (allow the permissions).
 * 3. Deploy it twice as a Web app (see the README):
 *      - "Sync"   : Execute as Me, Who has access: Anyone       -> URL goes into the phone app
 *      - "Viewer" : Execute as Me, Who has access: Only myself  -> open on your computer / embed in Google Sites
 */
const SECRET = 'CHANGE-THIS-to-your-own-long-password';

const P_COLS = ['App ID', 'Name', 'HRN', 'Age', 'Sex', 'Birthdate', 'Contact', 'Address', 'Diagnosis', 'Notes',
  'Photos folder', 'Created', 'Updated', 'Folder ID'];
const PH_COLS = ['Photo ID', 'Patient ID', 'Patient', 'HRN', 'Category', 'Note', 'Taken', 'Photo', 'File ID'];

/** Run once from the editor. Creates the "EyeRecords" Drive folder and the records spreadsheet. */
function setup() {
  if (SECRET.indexOf('CHANGE-THIS') === 0) throw new Error('First change SECRET at the top of the script, then Run setup again.');
  const ss = db_();
  Logger.log('Setup complete.');
  Logger.log('Records spreadsheet: ' + ss.getUrl());
  Logger.log('Drive folder: ' + root_().getUrl());
}

// ------------------------------------------------------------------ storage helpers

function root_() {
  const props = PropertiesService.getScriptProperties();
  const id = props.getProperty('FOLDER_ID');
  if (id) {
    try {
      const f = DriveApp.getFolderById(id);
      if (!f.isTrashed()) return f;
    } catch (e) { /* recreate */ }
  }
  const f = DriveApp.createFolder('EyeRecords');
  props.setProperty('FOLDER_ID', f.getId());
  return f;
}

function db_() {
  const props = PropertiesService.getScriptProperties();
  const id = props.getProperty('SHEET_ID');
  if (id) {
    try {
      return SpreadsheetApp.openById(id);
    } catch (e) { /* recreate */ }
  }
  const ss = SpreadsheetApp.create('EyeRecords Database');
  const p = ss.getSheets()[0];
  p.setName('Patients');
  p.getRange(1, 1, 1, P_COLS.length).setValues([P_COLS]).setFontWeight('bold');
  p.setFrozenRows(1);
  p.getRange('L:M').setNumberFormat('yyyy-mm-dd hh:mm');
  p.hideColumns(P_COLS.length);
  p.hideColumns(1);
  const ph = ss.insertSheet('Photos');
  ph.getRange(1, 1, 1, PH_COLS.length).setValues([PH_COLS]).setFontWeight('bold');
  ph.setFrozenRows(1);
  ph.getRange('G:G').setNumberFormat('yyyy-mm-dd hh:mm');
  ph.hideColumns(1, 2);
  ph.hideColumns(PH_COLS.length);
  DriveApp.getFileById(ss.getId()).moveTo(root_());
  props.setProperty('SHEET_ID', ss.getId());
  return ss;
}

function sheet_(name) { return db_().getSheetByName(name); }

/** Text cell: the leading ' keeps Sheets from turning "00123" into 123 or "=..." into a formula. */
function t_(v) {
  v = (v === null || v === undefined) ? '' : String(v);
  return v === '' ? '' : "'" + v;
}

/** Read a cell back as text. */
function s_(v) {
  if (v instanceof Date) return Utilities.formatDate(v, Session.getScriptTimeZone(), 'yyyy-MM-dd');
  v = (v === null || v === undefined) ? '' : String(v);
  return v.charAt(0) === "'" ? v.substring(1) : v;
}

function ms_(v) { return v instanceof Date ? v.getTime() : (Number(v) || 0); }

function findRow_(sh, id) {
  const n = sh.getLastRow();
  if (n < 2) return -1;
  const ids = sh.getRange(2, 1, n - 1, 1).getValues();
  for (let i = 0; i < ids.length; i++) if (s_(ids[i][0]) === String(id)) return i + 2;
  return -1;
}

function shortCat_(c) {
  return ({ 'Right eye (OD)': 'OD', 'Left eye (OS)': 'OS', 'Both eyes (OU)': 'OU' })[c] || c || 'Photo';
}

function folderName_(p) {
  return (p.name || 'Unnamed') + (p.hrn ? ' - HRN ' + p.hrn : '');
}

function photoName_(m) {
  return [m.dateLabel || '', shortCat_(m.category), m.caption ? '- ' + m.caption : ''].join(' ').trim().replace(/[\/\\]/g, '-') + '.jpg';
}

function photoRow_(m, patientName, hrn, fileId) {
  return [t_(m.id), t_(m.patientId), t_(patientName), t_(hrn), t_(m.category), t_(m.caption),
    new Date(Number(m.takenAt)),
    '=HYPERLINK("https://drive.google.com/file/d/' + fileId + '/view","View photo")',
    t_(fileId)];
}

function readPatients_() {
  const sh = sheet_('Patients');
  const n = sh.getLastRow();
  if (n < 2) return [];
  return sh.getRange(2, 1, n - 1, P_COLS.length).getValues()
    .filter(function (r) { return s_(r[0]) !== ''; })
    .map(function (r) {
      return {
        id: s_(r[0]), name: s_(r[1]), hrn: s_(r[2]), age: s_(r[3]), sex: s_(r[4]), birthdate: s_(r[5]),
        contact: s_(r[6]), address: s_(r[7]), diagnosis: s_(r[8]), notes: s_(r[9]),
        createdAt: ms_(r[11]), updatedAt: ms_(r[12]), folderId: s_(r[13])
      };
    });
}

function readPhotos_() {
  const sh = sheet_('Photos');
  const n = sh.getLastRow();
  if (n < 2) return [];
  return sh.getRange(2, 1, n - 1, PH_COLS.length).getValues()
    .filter(function (r) { return s_(r[0]) !== ''; })
    .map(function (r) {
      return {
        id: s_(r[0]), patientId: s_(r[1]), category: s_(r[4]), caption: s_(r[5]),
        takenAt: ms_(r[6]), fileId: s_(r[8])
      };
    });
}

// ------------------------------------------------------------------ phone sync API (POST)

const ACTIONS = {
  ping: function () {
    return {
      sheetUrl: db_().getUrl(),
      patients: Math.max(0, sheet_('Patients').getLastRow() - 1),
      photos: Math.max(0, sheet_('Photos').getLastRow() - 1)
    };
  },

  upsertPatient: function (req) {
    const p = req.patient;
    const sh = sheet_('Patients');
    let row = findRow_(sh, p.id);
    let folder = null;
    if (row > 0) {
      try {
        folder = DriveApp.getFolderById(s_(sh.getRange(row, P_COLS.length).getValue()));
        if (folder.isTrashed()) folder = null;
      } catch (e) { folder = null; }
    }
    if (!folder) folder = root_().createFolder(folderName_(p));
    else if (folder.getName() !== folderName_(p)) folder.setName(folderName_(p));

    const vals = [t_(p.id), t_(p.name), t_(p.hrn), t_(p.age), t_(p.sex), t_(p.birthdate), t_(p.contact),
      t_(p.address), t_(p.diagnosis), t_(p.notes),
      '=HYPERLINK("' + folder.getUrl() + '","Open folder")',
      new Date(Number(p.createdAt)), new Date(Number(p.updatedAt)), t_(folder.getId())];
    if (row < 0) row = sh.getLastRow() + 1;
    sh.getRange(row, 1, 1, vals.length).setValues([vals]);

    // keep the patient's name/HRN on their photo rows up to date
    const ph = sheet_('Photos');
    const n = ph.getLastRow();
    if (n > 1) {
      const ids = ph.getRange(2, 2, n - 1, 1).getValues();
      for (let i = 0; i < ids.length; i++) {
        if (s_(ids[i][0]) === String(p.id)) ph.getRange(i + 2, 3, 1, 2).setValues([[t_(p.name), t_(p.hrn)]]);
      }
    }
    return {};
  },

  uploadPhoto: function (req) {
    const m = req.photo;
    const sh = sheet_('Photos');
    const existing = findRow_(sh, m.id);
    if (existing > 0) return { fileId: s_(sh.getRange(existing, PH_COLS.length).getValue()) }; // already uploaded

    const ps = sheet_('Patients');
    const prow = findRow_(ps, m.patientId);
    if (prow < 0) throw new Error('Patient not synced yet');
    const pv = ps.getRange(prow, 1, 1, P_COLS.length).getValues()[0];
    const folder = DriveApp.getFolderById(s_(pv[P_COLS.length - 1]));
    const blob = Utilities.newBlob(Utilities.base64Decode(req.data), 'image/jpeg', photoName_(m));
    const file = folder.createFile(blob);
    const row = photoRow_(m, s_(pv[1]), s_(pv[2]), file.getId());
    sh.getRange(sh.getLastRow() + 1, 1, 1, row.length).setValues([row]);
    return { fileId: file.getId() };
  },

  updatePhoto: function (req) {
    const m = req.photo;
    const sh = sheet_('Photos');
    const row = findRow_(sh, m.id);
    if (row < 0) return {};
    sh.getRange(row, 5, 1, 2).setValues([[t_(m.category), t_(m.caption)]]);
    try { DriveApp.getFileById(s_(sh.getRange(row, PH_COLS.length).getValue())).setName(photoName_(m)); } catch (e) { }
    return {};
  },

  deletePhoto: function (req) {
    const sh = sheet_('Photos');
    const row = findRow_(sh, req.id);
    if (row < 0) return {};
    try { DriveApp.getFileById(s_(sh.getRange(row, PH_COLS.length).getValue())).setTrashed(true); } catch (e) { }
    sh.deleteRow(row);
    return {};
  },

  deletePatient: function (req) {
    const ps = sheet_('Patients');
    const row = findRow_(ps, req.id);
    if (row > 0) {
      try { DriveApp.getFolderById(s_(ps.getRange(row, P_COLS.length).getValue())).setTrashed(true); } catch (e) { }
      ps.deleteRow(row);
    }
    const ph = sheet_('Photos');
    const n = ph.getLastRow();
    if (n > 1) {
      const ids = ph.getRange(2, 2, n - 1, 1).getValues();
      for (let i = ids.length - 1; i >= 0; i--) if (s_(ids[i][0]) === String(req.id)) ph.deleteRow(i + 2);
    }
    return {};
  },

  listAll: function () {
    return { patients: readPatients_(), photos: readPhotos_() };
  },

  downloadPhoto: function (req) {
    return { data: Utilities.base64Encode(DriveApp.getFileById(req.fileId).getBlob().getBytes()) };
  }
};

function json_(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}

function doPost(e) {
  const lock = LockService.getScriptLock();
  let locked = false;
  try {
    const req = JSON.parse(e.postData.contents);
    if (SECRET.indexOf('CHANGE-THIS') === 0) return json_({ ok: false, code: 'AUTH', error: 'Change SECRET in the Google script first.' });
    if (req.secret !== SECRET) return json_({ ok: false, code: 'AUTH', error: 'Wrong secret key.' });
    const fn = ACTIONS[req.action];
    if (!fn) return json_({ ok: false, error: 'Unknown action: ' + req.action + '. Update the Google script.' });
    lock.waitLock(60000);
    locked = true;
    const result = fn(req) || {};
    result.ok = true;
    return json_(result);
  } catch (err) {
    return json_({ ok: false, error: String((err && err.message) || err) });
  } finally {
    if (locked) lock.releaseLock();
  }
}

// ------------------------------------------------------------------ desktop viewer (GET)

/** True only when you yourself (the script owner) are signed in and opening the page. */
function isOwner_() {
  const me = Session.getEffectiveUser().getEmail();
  const visitor = Session.getActiveUser().getEmail();
  return visitor !== '' && visitor === me;
}

function doGet() {
  if (!isOwner_()) {
    return HtmlService.createHtmlOutput(
      '<p style="font-family:sans-serif;padding:24px">EyeRecords sync is running.<br>' +
      'To view records, open the <b>Viewer</b> link (the deployment set to "Only myself").</p>');
  }
  return HtmlService.createHtmlOutputFromFile('Viewer')
    .setTitle('EyeRecords')
    .addMetaTag('viewport', 'width=device-width, initial-scale=1')
    .setXFrameOptionsMode(HtmlService.XFrameOptionsMode.ALLOWALL);
}

function requireOwner_() {
  if (!isOwner_()) throw new Error('Not allowed');
}

/** Called by the viewer page. */
function getData() {
  requireOwner_();
  return {
    patients: readPatients_(),
    photos: readPhotos_(),
    sheetUrl: db_().getUrl(),
    folderUrl: root_().getUrl(),
    loadedAt: Date.now()
  };
}

/** Small preview for the photo grid. */
function getThumb(fileId) {
  requireOwner_();
  const f = DriveApp.getFileById(fileId);
  let b = null;
  try { b = f.getThumbnail(); } catch (e) { b = null; }
  if (!b) b = f.getBlob();
  return 'data:' + (b.getContentType() || 'image/jpeg') + ';base64,' + Utilities.base64Encode(b.getBytes());
}

/** Full-size photo for the viewer. */
function getPhoto(fileId) {
  requireOwner_();
  const b = DriveApp.getFileById(fileId).getBlob();
  return 'data:image/jpeg;base64,' + Utilities.base64Encode(b.getBytes());
}
