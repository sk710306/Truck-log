package com.minu.trucklog;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.UUID;
import java.util.Map;
import java.util.HashMap;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.DocumentBuilderFactory;

public class MainActivity extends Activity {
    private static final int FILE_CHOOSER_REQ = 1001;
    private static final int TREE_CHOOSER_REQ = 1002;
    private static final int DIRECT_RESTORE_REQ = 1003;
    private static final int IMAGE_TREE_CHOOSER_REQ = 1004;
    private static final int ZIP_TREE_CHOOSER_REQ = 1005;
    private static final int ZIP_FOLDER_SAVE_REQ = 1006;
    private String pendingZipEmail = "";
    private static final String SUB_FOLDER = "차량운행일보/작업일지백업";
    private static final String IMAGE_SUB_FOLDER = "차량운행일보/이미지";

    private String getYearBackupFolder(String monthOrHint) {
        String yr = null;
        String mm = null;
        if (monthOrHint != null && monthOrHint.matches("^(\\d{4})-(\\d{2})$")) {
            yr = monthOrHint.substring(0, 4);
            mm = monthOrHint.substring(5, 7);
        } else if (monthOrHint != null && monthOrHint.matches("^\\d{4}$")) {
            yr = monthOrHint;
        } else if (monthOrHint != null) {
            java.util.regex.Matcher m1 = java.util.regex.Pattern.compile("(\\d{4})[-_/년\\s]*(0[1-9]|1[0-2])(?:월)?").matcher(monthOrHint);
            if (m1.find()) {
                yr = m1.group(1);
                mm = m1.group(2);
            } else {
                // Match YYYYMMDD_HHMM timestamp so vehicle number like 2041 is NEVER treated as a year
                java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("_(\\d{4})(0[1-9]|1[0-2])(?:0[1-9]|[12]\\d|3[01])_\\d{4}").matcher(monthOrHint);
                if (m2.find()) {
                    yr = m2.group(1);
                    mm = m2.group(2);
                }
            }
        }
        java.util.Date now = new java.util.Date();
        if (yr == null) {
            yr = new java.text.SimpleDateFormat("yyyy", java.util.Locale.KOREA).format(now);
        }
        if (mm == null) {
            mm = new java.text.SimpleDateFormat("MM", java.util.Locale.KOREA).format(now);
        }
        return SUB_FOLDER + "/" + yr + "년도";
    }

    private String[] extractYearMonthParts(String monthOrHint) {
        String yr = null;
        String mm = null;
        if (monthOrHint != null && monthOrHint.matches("^(\\d{4})-(\\d{2})$")) {
            yr = monthOrHint.substring(0, 4);
            mm = monthOrHint.substring(5, 7);
        } else if (monthOrHint != null) {
            java.util.regex.Matcher m1 = java.util.regex.Pattern.compile("(\\d{4})-(\\d{2})").matcher(monthOrHint);
            if (m1.find()) {
                yr = m1.group(1);
                mm = m1.group(2);
            } else {
                java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("_(\\d{4})(0[1-9]|1[0-2])(?:0[1-9]|[12]\\d|3[01])").matcher(monthOrHint);
                if (m2.find()) {
                    yr = m2.group(1);
                    mm = m2.group(2);
                }
            }
        }
        java.util.Date now = new java.util.Date();
        if (yr == null) {
            yr = new java.text.SimpleDateFormat("yyyy", java.util.Locale.KOREA).format(now);
        }
        if (mm == null) {
            mm = new java.text.SimpleDateFormat("MM", java.util.Locale.KOREA).format(now);
        }
        return new String[]{yr, mm};
    }

    private String getYearMonthImageFolder(String monthOrHint) {
        String[] ym = extractYearMonthParts(monthOrHint);
        return IMAGE_SUB_FOLDER + "/" + ym[0] + "년도/" + ym[1] + "월";
    }

    private void cleanupImageDuplicates(String subFolder, String filename, Uri keepUri) {
        if (filename == null || filename.trim().isEmpty()) return;
        String baseNoExt = filename.replaceAll("(?i)\\.(?:jpg|jpeg|png)$", "");
        String dupRegex = "(?i)^" + java.util.regex.Pattern.quote(baseNoExt) + "(?:\\s*\\(\\d+\\))?\\.(?:jpg|jpeg|png)$";
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentResolver resolver = getContentResolver();
                String[] projection = new String[]{
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.RELATIVE_PATH
                };
                String selection = MediaStore.Downloads.DISPLAY_NAME + " LIKE ?";
                String[] args = new String[]{ baseNoExt + "%" };
                List<Uri> toDelete = new ArrayList<>();
                try (Cursor c = resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null)) {
                    if (c != null) {
                        while (c.moveToNext()) {
                            long id = c.getLong(0);
                            String name = c.getString(1);
                            String rel = c.getString(2);
                            if (rel == null || !rel.contains(subFolder)) continue;
                            if (name == null || !name.matches(dupRegex)) continue;
                            Uri uri = Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, String.valueOf(id));
                            if (keepUri != null && keepUri.equals(uri)) continue;
                            toDelete.add(uri);
                        }
                    }
                }
                for (Uri u : toDelete) {
                    try { resolver.delete(u, null, null); } catch (Exception ignored) {}
                }
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), subFolder);
                if (!dir.exists() || !dir.isDirectory()) return;
                File[] files = dir.listFiles();
                if (files == null) return;
                for (File f : files) {
                    if (f != null && f.isFile() && f.getName().matches(dupRegex) && !f.getName().equalsIgnoreCase(filename)) {
                        try { f.delete(); } catch (Exception ignored) {}
                    }
                }
            }
        } catch (Exception ignored) {}
    }
    private static final String PREFS_NAME = "trucklog_prefs";
    private static final String KEY_TREE_URI = "backup_tree_uri";
    private static final String KEY_TREE_LABEL = "backup_tree_label";
    private static final String KEY_ZIP_TREE_URI = "zip_tree_uri";
    private static final String KEY_ZIP_TREE_LABEL = "zip_tree_label";
    private static final String KEY_IMAGE_TREE_URI = "image_tree_uri";
    private static final String KEY_IMAGE_TREE_LABEL = "image_tree_label";
    private static final String KEY_BACKUP_EMAIL = "backup_target_email";

    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);

        webView.addJavascriptInterface(new BackupBridge(), "AndroidBackup");
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                Uri initialUri = getSavedTreeDocumentUri();
                try {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("*/*");
                    if (initialUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri);
                    }
                    startActivityForResult(intent, FILE_CHOOSER_REQ);
                    return true;
                } catch (Exception e1) {
                    try {
                        Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                        fallback.addCategory(Intent.CATEGORY_OPENABLE);
                        fallback.setType("*/*");
                        startActivityForResult(Intent.createChooser(fallback, "백업 파일 선택"), FILE_CHOOSER_REQ);
                        return true;
                    } catch (Exception e2) {
                        filePathCallback.onReceiveValue(null);
                        filePathCallback = null;
                        return false;
                    }
                }
            }
        });

        setContentView(webView);
        webView.loadUrl("file:///android_asset/www/index.html");
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (webView != null) {
            webView.evaluateJavascript("window.__truckLogAutoSaveXlsx && window.__truckLogAutoSaveXlsx();", null);
        }
    }

    private SharedPreferences getPrefs() {
        return getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
    }

    private Uri getSavedTreeUri() {
        String s = getPrefs().getString(KEY_TREE_URI, null);
        if (s == null || s.isEmpty()) return null;
        try {
            return Uri.parse(s);
        } catch (Exception e) {
            return null;
        }
    }

    private Uri getSavedTreeDocumentUri() {
        Uri treeUri = getSavedTreeUri();
        if (treeUri == null) return null;
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
        } catch (Exception e) {
            return null;
        }
    }

    private Uri getSavedImageTreeUri() {
        String s = getPrefs().getString(KEY_IMAGE_TREE_URI, null);
        if (s == null || s.isEmpty()) return null;
        try {
            return Uri.parse(s);
        } catch (Exception e) {
            return null;
        }
    }

    private Uri getSavedImageTreeDocumentUri() {
        Uri treeUri = getSavedImageTreeUri();
        if (treeUri == null) return null;
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
        } catch (Exception e) {
            return null;
        }
    }

    private String getOrCreateChildDirectory(ContentResolver resolver, Uri treeUri, String parentDocId, String dirName) {
        try {
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId);
            String[] projection = new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            };
            try (Cursor c = resolver.query(childrenUri, projection, null, null, null)) {
                if (c != null) {
                    while (c.moveToNext()) {
                        String docId = c.getString(0);
                        String name = c.getString(1);
                        String mime = c.getString(2);
                        if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime) && dirName.equals(name)) {
                            return docId;
                        }
                    }
                }
            }
            Uri parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId);
            Uri created = DocumentsContract.createDocument(resolver, parentUri, DocumentsContract.Document.MIME_TYPE_DIR, dirName);
            if (created != null) {
                return DocumentsContract.getDocumentId(created);
            }
        } catch (Exception ignored) { }
        return null;
    }

    private String writeImageToTreeOverwrite(Uri treeUri, String filename, String mimeType, byte[] bytes) {
        try {
            ContentResolver resolver = getContentResolver();
            String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
            String[] ym = extractYearMonthParts(filename);
            String yearDirName = ym[0] + "년도";
            String monthDirName = ym[1] + "월";

            String yearDocId = getOrCreateChildDirectory(resolver, treeUri, treeDocId, yearDirName);
            String targetDocId = treeDocId;
            String subPathLabel = "";
            if (yearDocId != null) {
                String monthDocId = getOrCreateChildDirectory(resolver, treeUri, yearDocId, monthDirName);
                if (monthDocId != null) {
                    targetDocId = monthDocId;
                    subPathLabel = "/" + yearDirName + "/" + monthDirName;
                } else {
                    targetDocId = yearDocId;
                    subPathLabel = "/" + yearDirName;
                }
            }

            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, targetDocId);
            String baseNoExt = filename.replaceAll("(?i)\\.(?:jpg|jpeg|png)$", "");
            String dupRegex = "(?i)^" + java.util.regex.Pattern.quote(baseNoExt) + "(?:\\s*\\(\\d+\\))?\\.(?:jpg|jpeg|png)$";
            String[] projection = new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            };
            Uri exactExisting = null;
            List<Uri> extrasToDelete = new ArrayList<>();
            try (Cursor c = resolver.query(childrenUri, projection, null, null, null)) {
                if (c != null) {
                    while (c.moveToNext()) {
                        String docId = c.getString(0);
                        String name = c.getString(1);
                        if (name == null) continue;
                        Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                        if (name.equalsIgnoreCase(filename) && exactExisting == null) {
                            exactExisting = docUri;
                        } else if (name.matches(dupRegex)) {
                            extrasToDelete.add(docUri);
                        }
                    }
                }
            }
            if (exactExisting != null && overwriteDownloadUri(exactExisting, bytes)) {
                for (Uri u : extrasToDelete) {
                    try { DocumentsContract.deleteDocument(resolver, u); } catch (Exception ignored) { }
                }
                return "OK:" + formatTreeLabel(treeUri) + subPathLabel + "/" + filename;
            }
            if (exactExisting != null) {
                extrasToDelete.add(exactExisting);
            }
            for (Uri u : extrasToDelete) {
                try { DocumentsContract.deleteDocument(resolver, u); } catch (Exception ignored) { }
            }
            Uri parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, targetDocId);
            Uri docUri = DocumentsContract.createDocument(resolver, parentUri, mimeType, filename);
            if (docUri == null) return null;
            try (OutputStream os = resolver.openOutputStream(docUri, "w")) {
                if (os == null) return null;
                os.write(bytes);
                os.flush();
            }
            return "OK:" + formatTreeLabel(treeUri) + subPathLabel + "/" + filename;
        } catch (Exception e) {
            return null;
        }
    }

    private String formatTreeLabel(Uri treeUri) {
        try {
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            if (docId != null && docId.contains(":")) {
                String[] parts = docId.split(":", 2);
                String vol = "primary".equalsIgnoreCase(parts[0]) ? "내장저장소" : parts[0];
                String path = parts[1];
                return path.isEmpty() ? vol : vol + "/" + path;
            }
            return docId != null ? docId : treeUri.toString();
        } catch (Exception e) {
            return treeUri.toString();
        }
    }


    private Uri findExistingDownloadUri(String yrFolder, String filename) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || filename == null) return null;
        try {
            ContentResolver resolver = getContentResolver();
            String[] projection = new String[]{
                MediaStore.Downloads._ID,
                MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.RELATIVE_PATH
            };
            String sel = MediaStore.Downloads.DISPLAY_NAME + " = ?";
            String[] args = new String[]{ filename };
            try (Cursor c = resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, sel, args, null)) {
                if (c != null) {
                    while (c.moveToNext()) {
                        long id = c.getLong(0);
                        String rel = c.getString(2);
                        if (rel != null && rel.contains(yrFolder)) {
                            return Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, String.valueOf(id));
                        }
                    }
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    private boolean overwriteDownloadUri(Uri uri, byte[] bytes) {
        ContentResolver resolver = getContentResolver();
        String[] modes = new String[]{ "rwt", "wt", "w" };
        for (String mode : modes) {
            try {
                try (android.os.ParcelFileDescriptor pfd = resolver.openFileDescriptor(uri, mode)) {
                    if (pfd != null) {
                        try (FileOutputStream fos = new FileOutputStream(pfd.getFileDescriptor())) {
                            fos.getChannel().truncate(0);
                            fos.write(bytes);
                            fos.flush();
                            return true;
                        }
                    }
                }
            } catch (Exception ignored) { }
            try (OutputStream out = resolver.openOutputStream(uri, mode)) {
                if (out != null) {
                    out.write(bytes);
                    out.flush();
                    return true;
                }
            } catch (Exception ignored) { }
        }
        return false;
    }

    private String extractMonthFromBackupName(String name) {
        if (name == null) return null;
        String lower = name.toLowerCase();
        if (!name.startsWith("작업일지_") || !(lower.endsWith(".xlsx") || lower.endsWith(".json"))) return null;
        // New format (v1.0.71+): 작업일지_차량번호_YYYY-MM_HHMM.(xlsx|json) or YYYY-MM.(xlsx|json)
        java.util.regex.Matcher ymFmt = java.util.regex.Pattern.compile("_(20\\d{2})-(\\d{2})(?:_\\d{4})?(?:\\s*\\(\\d+\\))?\\.(?:xlsx|json)$", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(name);
        if (ymFmt.find()) {
            return ymFmt.group(1) + "-" + ymFmt.group(2);
        }
        // Previous format: 작업일지_차량번호_YYYYMMDD_HHMM.(xlsx|json)
        java.util.regex.Matcher newFmt = java.util.regex.Pattern.compile("_(\\d{4})(\\d{2})\\d{2}_\\d{4}\\.(?:xlsx|json)$", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(name);
        if (newFmt.find()) {
            return newFmt.group(1) + "-" + newFmt.group(2);
        }
        // Legacy format: 작업일지_YYYY-MM_...xlsx or 작업일지_백업_YYYY-MM_...json
        if (lower.endsWith(".xlsx") && name.length() >= 12) {
            String m = name.substring(5, 12);
            if (m.matches("\\d{4}-\\d{2}")) return m;
        }
        if (name.startsWith("작업일지_백업_") && lower.endsWith(".json") && name.length() >= 15) {
            String m = name.substring(8, 15);
            if (m.matches("\\d{4}-\\d{2}")) return m;
        }
        return null;
    }

    private String extractMonthFromXlsxName(String name) {
        return extractMonthFromBackupName(name);
    }

    private String writeBytesToTreeOverwrite(Uri treeUri, String filename, String mimeType, byte[] bytes, String keepMonth) {
        try {
            ContentResolver resolver = getContentResolver();
            String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
            String treeLabel = formatTreeLabel(treeUri);
            String yrFolderFull = getYearBackupFolder((keepMonth != null && !keepMonth.isEmpty()) ? keepMonth : filename);
            String yearDirName = yrFolderFull.substring(yrFolderFull.lastIndexOf('/') + 1); // e.g. "2026년도"

            String targetDocId = treeDocId;
            String subPathLabel = "";
            java.util.regex.Matcher treeYrMatcher = java.util.regex.Pattern.compile(".*[/\\\\]((19|20)\\d{2})(?:년도)?[/\\\\]?$").matcher(treeLabel == null ? "" : treeLabel);
            if (treeYrMatcher.matches()) {
                String folderYr = treeYrMatcher.group(1) + "년도";
                if (!folderYr.equals(yearDirName)) {
                    return "ERR:wrong_year_folder|" + yearDirName + " 자료가 " + folderYr + " 폴더에 저장되지 않도록 막았어요. 설정의 백업 폴더를 '작업일지백업'으로 지정해 주세요.";
                }
            } else {
                String parentForYear = treeDocId;
                String subBackup = new BackupBridge().findChildDirRecursive(resolver, treeUri, treeDocId, "작업일지백업", 0);
                if (subBackup != null && !subBackup.isEmpty()) {
                    parentForYear = subBackup;
                }
                String yearDocId = getOrCreateChildDirectory(resolver, treeUri, parentForYear, yearDirName);
                if (yearDocId != null) {
                    targetDocId = yearDocId;
                    subPathLabel = (parentForYear.equals(treeDocId) ? "" : "/작업일지백업") + "/" + yearDirName;
                }
            }

            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, targetDocId);
            String[] projection = new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            };
            List<Uri> toDelete = new ArrayList<>();
            try (Cursor c = resolver.query(childrenUri, projection, null, null, null)) {
                if (c != null) {
                    while (c.moveToNext()) {
                        String docId = c.getString(0);
                        String name = c.getString(1);
                        if (name == null) continue;
                        boolean sameName = name.equals(filename);
                        boolean sameMonthSameType = false;
                        if (keepMonth != null && keepMonth.matches("\\d{4}-\\d{2}")) {
                            String fm = extractMonthFromBackupName(name);
                            boolean bothXlsx = filename.toLowerCase().endsWith(".xlsx") && name.toLowerCase().endsWith(".xlsx");
                            boolean bothJson = filename.toLowerCase().endsWith(".json") && name.toLowerCase().endsWith(".json");
                            if (fm != null && fm.equals(keepMonth) && (bothXlsx || bothJson)) {
                                sameMonthSameType = true;
                            }
                        }
                        if (sameName || sameMonthSameType) {
                            toDelete.add(DocumentsContract.buildDocumentUriUsingTree(treeUri, docId));
                        }
                    }
                }
            }
            Uri exactExisting = null;
            List<Uri> extrasToDelete = new ArrayList<>();
            try (Cursor c2 = resolver.query(childrenUri, projection, null, null, null)) {
                if (c2 != null) {
                    while (c2.moveToNext()) {
                        String docId = c2.getString(0);
                        String name = c2.getString(1);
                        if (name == null) continue;
                        Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                        if (name.equalsIgnoreCase(filename) && exactExisting == null) {
                            exactExisting = docUri;
                        } else if (toDelete.contains(docUri)) {
                            extrasToDelete.add(docUri);
                        }
                    }
                }
            }
            if (exactExisting != null && overwriteDownloadUri(exactExisting, bytes)) {
                for (Uri u : extrasToDelete) {
                    try { DocumentsContract.deleteDocument(resolver, u); } catch (Exception ignored) { }
                }
                return "OK:" + treeLabel + subPathLabel + "/" + filename;
            }
            for (Uri u : toDelete) {
                try { DocumentsContract.deleteDocument(resolver, u); } catch (Exception ignored) { }
            }
            Uri parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, targetDocId);
            Uri created = DocumentsContract.createDocument(resolver, parentUri, mimeType != null ? mimeType : "application/octet-stream", filename);
            if (created == null) return null;
            try (OutputStream out = resolver.openOutputStream(created, "w")) {
                if (out == null) return null;
                out.write(bytes);
                out.flush();
            }
            return "OK:" + treeLabel + subPathLabel + "/" + filename;
        } catch (Exception e) {
            return null;
        }
    }

    private void cleanupDownloadsByName(String subFolder, String filename) {
        cleanupDownloadsByName(subFolder, filename, null);
    }

    private void cleanupDownloadsByName(String subFolder, String filename, String keepMonth) {
        if (filename == null || filename.trim().isEmpty()) return;
        String lowerTarget = filename.toLowerCase();
        boolean isJson = lowerTarget.endsWith(".json");
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentResolver resolver = getContentResolver();
                String[] projection = new String[]{
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.RELATIVE_PATH
                };
                String selection = (keepMonth != null && isJson)
                    ? MediaStore.Downloads.DISPLAY_NAME + " LIKE ?"
                    : MediaStore.Downloads.DISPLAY_NAME + " LIKE ?";
                String baseNoExt = filename.replaceAll("\\.(?:xlsx|json)$", "");
                String[] args = (keepMonth != null && isJson)
                    ? new String[]{ "작업일지_%.json" }
                    : new String[]{ baseNoExt + "%" };
                List<Uri> toDelete = new ArrayList<>();
                try (Cursor c = resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null)) {
                    if (c != null) {
                        while (c.moveToNext()) {
                            long id = c.getLong(0);
                            String name = c.getString(1);
                            String rel = c.getString(2);
                            if (rel == null || !rel.contains(subFolder)) continue;
                            boolean sameName = filename.equalsIgnoreCase(name);
                            String fm = extractMonthFromBackupName(name);
                            boolean sameMonthJson = (keepMonth != null && isJson && fm != null && fm.equals(keepMonth));
                            if (sameName || sameMonthJson) {
                                toDelete.add(Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, String.valueOf(id)));
                            }
                        }
                    }
                }
                for (Uri u : toDelete) {
                    try { resolver.delete(u, null, null); } catch (Exception ignored) { }
                }
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), subFolder);
                if (keepMonth != null && isJson && dir.exists()) {
                    File[] files = dir.listFiles();
                    if (files != null) {
                        for (File f : files) {
                            String fm = extractMonthFromBackupName(f.getName());
                            if (filename.equalsIgnoreCase(f.getName()) || (fm != null && fm.equals(keepMonth) && f.getName().toLowerCase().endsWith(".json"))) {
                                try { f.delete(); } catch (Exception ignored) { }
                            }
                        }
                    }
                } else {
                    File f = new File(dir, filename);
                    if (f.exists()) {
                        try { f.delete(); } catch (Exception ignored) { }
                    }
                }
            }
        } catch (Exception ignored) { }
    }

    private void cleanupDownloadsXlsx(String filename, String keepMonth) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentResolver resolver = getContentResolver();
                String[] projection = new String[]{
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.RELATIVE_PATH
                };
                String selection = MediaStore.Downloads.DISPLAY_NAME + " LIKE ?";
                String[] args = new String[]{ "작업일지_%.xlsx" };
                List<Uri> toDelete = new ArrayList<>();
                try (Cursor c = resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null)) {
                    if (c != null) {
                        while (c.moveToNext()) {
                            long id = c.getLong(0);
                            String name = c.getString(1);
                            String rel = c.getString(2);
                            String __yrCheck = getYearBackupFolder((keepMonth != null && !keepMonth.isEmpty()) ? keepMonth : filename);
                            if (rel == null || !rel.contains(__yrCheck)) continue;
                            boolean sameName = filename != null && filename.equals(name);
                            boolean sameMonthXlsx = false;
                            if (keepMonth != null && keepMonth.matches("\\d{4}-\\d{2}")) {
                                String fm = extractMonthFromXlsxName(name);
                                if (fm != null && fm.equals(keepMonth)) {
                                    sameMonthXlsx = true;
                                }
                            }
                            if (sameName || sameMonthXlsx) {
                                toDelete.add(Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, String.valueOf(id)));
                            }
                        }
                    }
                }
                for (Uri u : toDelete) {
                    try { resolver.delete(u, null, null); } catch (Exception ignored) { }
                }
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), getYearBackupFolder(keepMonth));
                File[] files = dir.listFiles();
                if (files != null) {
                    for (File f : files) {
                        String name = f.getName();
                        boolean sameName = filename != null && filename.equals(name);
                        boolean sameMonthXlsx = false;
                        if (keepMonth != null && keepMonth.matches("\\d{4}-\\d{2}")) {
                            String fm = extractMonthFromXlsxName(name);
                            if (fm != null && fm.equals(keepMonth)) {
                                sameMonthXlsx = true;
                            }
                        }
                        if (sameName || sameMonthXlsx) {
                            try { f.delete(); } catch (Exception ignored) { }
                        }
                    }
                }
            }
        } catch (Exception ignored) { }
    }

    private String writeBytesToTree(Uri treeUri, String filename, String mimeType, byte[] bytes) {
        try {
            ContentResolver resolver = getContentResolver();
            String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
            Uri parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId);
            Uri created = DocumentsContract.createDocument(
                resolver,
                parentDocUri,
                mimeType != null ? mimeType : "application/octet-stream",
                filename
            );
            if (created == null) return null;
            try (OutputStream out = resolver.openOutputStream(created)) {
                if (out == null) return null;
                out.write(bytes);
                out.flush();
            }
            String label = getPrefs().getString(KEY_TREE_LABEL, "");
            return "OK:" + (label.isEmpty() ? filename : label + "/" + filename);
        } catch (Exception e) {
            return null;
        }
    }

    private String readUriUtf8(Uri uri) throws Exception {
        byte[] raw;
        try (InputStream in = getContentResolver().openInputStream(uri);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            if (in == null) throw new Exception("open_failed");
            byte[] buf = new byte[4096];
            int len;
            while ((len = in.read(buf)) != -1) {
                bos.write(buf, 0, len);
            }
            raw = bos.toByteArray();
        }
        // Detect .xlsx (ZIP header PK\x03\x04) and convert sheet1 to CSV text
        if (raw.length >= 4 && raw[0] == 0x50 && raw[1] == 0x4B && raw[2] == 0x03 && raw[3] == 0x04) {
            return xlsxBytesToAppJsonOrCsv(raw, getDisplayName(uri));
        }
        return new String(raw, StandardCharsets.UTF_8);
    }

    private int colRefToIndex(String cellRef) {
        int col = 0;
        for (int i = 0; i < cellRef.length(); i++) {
            char ch = cellRef.charAt(i);
            if (ch >= 'A' && ch <= 'Z') {
                col = col * 26 + (ch - 'A' + 1);
            } else if (ch >= 'a' && ch <= 'z') {
                col = col * 26 + (ch - 'a' + 1);
            } else {
                break;
            }
        }
        return Math.max(0, col - 1);
    }

    private String csvEscapeJava(String v) {
        if (v == null) return "";
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            return "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }


    private double parseNum(String s) {
        if (s == null) return 0;
        String clean = s.replaceAll("[^0-9.-]", "");
        if (clean.isEmpty() || "-".equals(clean) || ".".equals(clean)) return 0;
        try { return Double.parseDouble(clean); } catch (Exception e) { return 0; }
    }

    private String numStrOrEmpty(String s) {
        double v = parseNum(s);
        if (v == 0) return "";
        if (v == Math.floor(v)) return String.valueOf((long) v);
        return String.valueOf(v);
    }

    private String normDate(String s) {
        if (s == null) return "";
        String t = s.trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d{4})[-./](\\d{1,2})[-./](\\d{1,2})").matcher(t);
        if (m.find()) {
            return String.format("%s-%02d-%02d", m.group(1), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
        }
        return t;
    }

    private List<List<String>> parseSheetXml(byte[] sheetBytes, List<String> sharedStrings, DocumentBuilderFactory dbf) throws Exception {
        List<List<String>> rows = new ArrayList<>();
        Document sheetDoc = dbf.newDocumentBuilder().parse(new ByteArrayInputStream(sheetBytes));
        NodeList rowNodes = sheetDoc.getElementsByTagName("row");
        for (int r = 0; r < rowNodes.getLength(); r++) {
            Element rowEl = (Element) rowNodes.item(r);
            NodeList cNodes = rowEl.getElementsByTagName("c");
            List<String> cols = new ArrayList<>();
            for (int ci = 0; ci < cNodes.getLength(); ci++) {
                Element cEl = (Element) cNodes.item(ci);
                String ref = cEl.getAttribute("r");
                int idx = (ref != null && !ref.isEmpty()) ? colRefToIndex(ref) : cols.size();
                while (cols.size() <= idx) cols.add("");
                String type = cEl.getAttribute("t");
                String val = "";
                if ("inlineStr".equals(type)) {
                    NodeList tList = cEl.getElementsByTagName("t");
                    if (tList.getLength() > 0) val = tList.item(0).getTextContent();
                } else if ("s".equals(type)) {
                    NodeList vList = cEl.getElementsByTagName("v");
                    if (vList.getLength() > 0) {
                        int sIdx = Integer.parseInt(vList.item(0).getTextContent().trim());
                        if (sIdx >= 0 && sIdx < sharedStrings.size()) val = sharedStrings.get(sIdx);
                    }
                } else {
                    NodeList vList = cEl.getElementsByTagName("v");
                    if (vList.getLength() > 0) val = vList.item(0).getTextContent();
                }
                cols.set(idx, val != null ? val.trim() : "");
            }
            rows.add(cols);
        }
        return rows;
    }

    private String cellAt(List<String> row, int i) {
        return (row != null && i >= 0 && i < row.size()) ? row.get(i).trim() : "";
    }

    private String xlsxBytesToAppJsonOrCsv(byte[] zipBytes, String filename) throws Exception {
        byte[] sharedStringsBytes = null;
        byte[] workbookBytes = null;
        byte[] relsBytes = null;
        Map<String, byte[]> entryMap = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName().replace('\\', '/');
                byte[] b = readAllBytes(zis);
                entryMap.put(name, b);
                if ("xl/sharedStrings.xml".equalsIgnoreCase(name)) sharedStringsBytes = b;
                else if ("xl/workbook.xml".equalsIgnoreCase(name)) workbookBytes = b;
                else if ("xl/_rels/workbook.xml.rels".equalsIgnoreCase(name)) relsBytes = b;
                zis.closeEntry();
            }
        }
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(false);
        List<String> sharedStrings = new ArrayList<>();
        if (sharedStringsBytes != null) {
            Document ssDoc = dbf.newDocumentBuilder().parse(new ByteArrayInputStream(sharedStringsBytes));
            NodeList siList = ssDoc.getElementsByTagName("si");
            for (int i = 0; i < siList.getLength(); i++) {
                Element si = (Element) siList.item(i);
                NodeList tList = si.getElementsByTagName("t");
                StringBuilder sb = new StringBuilder();
                for (int j = 0; j < tList.getLength(); j++) sb.append(tList.item(j).getTextContent());
                sharedStrings.add(sb.toString());
            }
        }
        Map<String, String> relTarget = new HashMap<>();
        if (relsBytes != null) {
            Document rDoc = dbf.newDocumentBuilder().parse(new ByteArrayInputStream(relsBytes));
            NodeList rNodes = rDoc.getElementsByTagName("Relationship");
            for (int i = 0; i < rNodes.getLength(); i++) {
                Element el = (Element) rNodes.item(i);
                String id = el.getAttribute("Id");
                String tgt = el.getAttribute("Target").replace('\\', '/');
                if (tgt.startsWith("/")) tgt = tgt.substring(1);
                if (!tgt.startsWith("xl/")) tgt = "xl/" + tgt;
                relTarget.put(id, tgt);
            }
        }
        Map<String, List<List<String>>> sheets = new HashMap<>();
        if (workbookBytes != null) {
            Document wbDoc = dbf.newDocumentBuilder().parse(new ByteArrayInputStream(workbookBytes));
            NodeList sNodes = wbDoc.getElementsByTagName("sheet");
            for (int i = 0; i < sNodes.getLength(); i++) {
                Element el = (Element) sNodes.item(i);
                String sName = el.getAttribute("name").trim();
                String rId = el.getAttribute("r:id");
                String path = relTarget.get(rId);
                if (path == null) path = "xl/worksheets/sheet" + (i + 1) + ".xml";
                byte[] sb = entryMap.get(path);
                if (sb != null) {
                    sheets.put(sName, parseSheetXml(sb, sharedStrings, dbf));
                }
            }
        }
        boolean isAppFormat = sheets.containsKey("환봉") || sheets.containsKey("고철") || sheets.containsKey("슈레더") || sheets.containsKey("연료") || sheets.containsKey("정비") || sheets.containsKey("결산");
        if (!isAppFormat) {
            return xlsxBytesToCsv(zipBytes);
        }
        String month = null;
        String truckNo = "2041";
        for (List<List<String>> rows : sheets.values()) {
            if (!rows.isEmpty()) {
                List<String> r0 = rows.get(0);
                for (int i = 0; i < r0.size() - 1; i++) {
                    String k = r0.get(i).trim();
                    String v = r0.get(i + 1).trim();
                    if ("대상월".equals(k) && v.matches("\\d{4}-\\d{2}")) month = v;
                    if ("차량번호".equals(k) && !v.isEmpty()) truckNo = v;
                }
            }
        }
        if (month == null && filename != null) {
            java.util.regex.Matcher m1 = java.util.regex.Pattern.compile("(\\d{4}-\\d{2})").matcher(filename);
            if (m1.find()) month = m1.group(1);
            else {
                java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("(\\d{4})(\\d{2})\\d{2}").matcher(filename);
                if (m2.find()) month = m2.group(1) + "-" + m2.group(2);
            }
        }
        if (month == null) month = new java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.KOREA).format(new java.util.Date());

        JSONObject dataObj = new JSONObject();
        dataObj.put("settings:truckNumber", truckNo);

        if (sheets.containsKey("환봉")) {
            JSONArray arr = new JSONArray();
            List<List<String>> rows = sheets.get("환봉");
            for (int r = 2; r < rows.size(); r++) {
                List<String> row = rows.get(r);
                String c0 = cellAt(row, 0);
                if (c0.isEmpty() || c0.startsWith("합계")) continue;
                String dt = normDate(c0);
                if (!dt.matches("\\d{4}-\\d{2}-\\d{2}")) continue;
                double fare = parseNum(cellAt(row, 6));
                double vat = parseNum(cellAt(row, 7));
                double rev = parseNum(cellAt(row, 8));
                if (rev == 0) rev = fare + vat;
                JSONObject o = new JSONObject();
                o.put("id", UUID.randomUUID().toString().replace("-", "").substring(0, 12));
                o.put("date", dt);
                o.put("from", cellAt(row, 1));
                o.put("to", cellAt(row, 2));
                o.put("client", cellAt(row, 3));
                o.put("item", cellAt(row, 4));
                o.put("weight", (long) parseNum(cellAt(row, 5)));
                o.put("fare", (long) fare);
                o.put("vat", (long) vat);
                o.put("revenue", (long) rev);
                o.put("note", cellAt(row, 9));
                arr.put(o);
            }
            dataObj.put("entries:" + month + ":hwanbong", arr);
        }

        String[] tKeys = new String[]{"gocheol", "shredder"};
        String[] tNames = new String[]{"고철", "슈레더"};
        for (int ti = 0; ti < 2; ti++) {
            if (!sheets.containsKey(tNames[ti])) continue;
            JSONArray arr = new JSONArray();
            List<List<String>> rows = sheets.get(tNames[ti]);
            for (int r = 2; r < rows.size(); r++) {
                List<String> row = rows.get(r);
                String c0 = cellAt(row, 0);
                if (c0.isEmpty() || c0.startsWith("합계")) continue;
                String dt = normDate(c0);
                if (!dt.matches("\\d{4}-\\d{2}-\\d{2}")) continue;
                double fare = parseNum(cellAt(row, 8));
                double vat = parseNum(cellAt(row, 9));
                double rev = parseNum(cellAt(row, 10));
                if (rev == 0) rev = fare + vat;
                JSONObject o = new JSONObject();
                o.put("id", UUID.randomUUID().toString().replace("-", "").substring(0, 12));
                o.put("date", dt);
                o.put("from", cellAt(row, 1));
                o.put("to", cellAt(row, 2));
                o.put("client", cellAt(row, 3));
                o.put("item", cellAt(row, 4));
                o.put("loadWeight", (long) parseNum(cellAt(row, 5)));
                o.put("lossWeight", (long) parseNum(cellAt(row, 6)));
                o.put("deliverWeight", (long) parseNum(cellAt(row, 7)));
                o.put("fare", (long) fare);
                o.put("vat", (long) vat);
                o.put("revenue", (long) rev);
                o.put("note", cellAt(row, 11));
                arr.put(o);
            }
            dataObj.put("entries:" + month + ":" + tKeys[ti], arr);
        }

        if (sheets.containsKey("연료")) {
            JSONArray arr = new JSONArray();
            List<List<String>> rows = sheets.get("연료");
            for (int r = 2; r < rows.size(); r++) {
                List<String> row = rows.get(r);
                String c0 = cellAt(row, 0);
                if (c0.isEmpty() || c0.startsWith("합계")) continue;
                String dt = normDate(c0);
                if (!dt.matches("\\d{4}-\\d{2}-\\d{2}")) continue;
                JSONObject o = new JSONObject();
                o.put("id", UUID.randomUUID().toString().replace("-", "").substring(0, 12));
                o.put("date", dt);
                o.put("dieselLiters", parseNum(cellAt(row, 1)));
                o.put("dieselAmount", (long) parseNum(cellAt(row, 2)));
                o.put("subsidy", (long) parseNum(cellAt(row, 3)));
                o.put("discount", (long) parseNum(cellAt(row, 4)));
                o.put("ureaLiters", parseNum(cellAt(row, 5)));
                o.put("ureaAmount", (long) parseNum(cellAt(row, 6)));
                o.put("note", cellAt(row, 8));
                arr.put(o);
            }
            dataObj.put("entries:" + month + ":fuel", arr);
        }

        if (sheets.containsKey("정비")) {
            JSONArray arr = new JSONArray();
            List<List<String>> rows = sheets.get("정비");
            for (int r = 2; r < rows.size(); r++) {
                List<String> row = rows.get(r);
                String c0 = cellAt(row, 0);
                if (c0.isEmpty() || c0.startsWith("합계")) continue;
                String dt = normDate(c0);
                if (!dt.matches("\\d{4}-\\d{2}-\\d{2}")) continue;
                JSONObject o = new JSONObject();
                o.put("id", UUID.randomUUID().toString().replace("-", "").substring(0, 12));
                o.put("date", dt);
                o.put("item", cellAt(row, 1));
                o.put("mileage", (long) parseNum(cellAt(row, 2)));
                o.put("amount", (long) parseNum(cellAt(row, 3)));
                o.put("note", cellAt(row, 4));
                arr.put(o);
            }
            dataObj.put("entries:" + month + ":maintenance", arr);
        }

        if (sheets.containsKey("결산")) {
            JSONArray fixed = new JSONArray();
            JSONArray vari = new JSONArray();
            List<List<String>> rows = sheets.get("결산");
            for (int r = 2; r < rows.size(); r++) {
                List<String> row = rows.get(r);
                String cat = cellAt(row, 0);
                String lbl = cellAt(row, 1);
                long amt = (long) parseNum(cellAt(row, 2));
                if ("고정비".equals(cat) && !lbl.isEmpty()) {
                    JSONObject o = new JSONObject();
                    o.put("id", UUID.randomUUID().toString().replace("-", "").substring(0, 12));
                    o.put("label", lbl);
                    o.put("amount", amt);
                    fixed.put(o);
                } else if ("변동비".equals(cat) && !lbl.isEmpty()) {
                    JSONObject o = new JSONObject();
                    o.put("id", UUID.randomUUID().toString().replace("-", "").substring(0, 12));
                    o.put("label", lbl);
                    o.put("amount", amt);
                    vari.put(o);
                }
            }
            JSONObject st = new JSONObject();
            st.put("fixedItems", fixed);
            st.put("variableItems", vari);
            dataObj.put("settlement:" + month, st);
        }

        JSONObject root = new JSONObject();
        root.put("app", "truck-log");
        root.put("version", "1.0.118");
        root.put("data", dataObj);
        return root.toString();
    }

    private String xlsxBytesToCsv(byte[] zipBytes) throws Exception {
        byte[] sharedStringsBytes = null;
        byte[] sheet1Bytes = null;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName().replace('\\', '/');
                if ("xl/sharedStrings.xml".equalsIgnoreCase(name)) {
                    sharedStringsBytes = readAllBytes(zis);
                } else if ("xl/worksheets/sheet1.xml".equalsIgnoreCase(name)) {
                    sheet1Bytes = readAllBytes(zis);
                }
                zis.closeEntry();
            }
        }
        if (sheet1Bytes == null) {
            throw new Exception("xlsx_sheet1_not_found");
        }
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(false);
        List<String> sharedStrings = new ArrayList<>();
        if (sharedStringsBytes != null) {
            Document ssDoc = dbf.newDocumentBuilder().parse(new ByteArrayInputStream(sharedStringsBytes));
            NodeList siList = ssDoc.getElementsByTagName("si");
            for (int i = 0; i < siList.getLength(); i++) {
                Element si = (Element) siList.item(i);
                NodeList tList = si.getElementsByTagName("t");
                StringBuilder sb = new StringBuilder();
                for (int j = 0; j < tList.getLength(); j++) {
                    sb.append(tList.item(j).getTextContent());
                }
                sharedStrings.add(sb.toString());
            }
        }
        Document sheetDoc = dbf.newDocumentBuilder().parse(new ByteArrayInputStream(sheet1Bytes));
        NodeList rowNodes = sheetDoc.getElementsByTagName("row");
        StringBuilder csv = new StringBuilder();
        for (int r = 0; r < rowNodes.getLength(); r++) {
            Element rowEl = (Element) rowNodes.item(r);
            NodeList cNodes = rowEl.getElementsByTagName("c");
            List<String> cols = new ArrayList<>();
            for (int ci = 0; ci < cNodes.getLength(); ci++) {
                Element cEl = (Element) cNodes.item(ci);
                String ref = cEl.getAttribute("r");
                int idx = (ref != null && !ref.isEmpty()) ? colRefToIndex(ref) : cols.size();
                while (cols.size() <= idx) cols.add("");
                String type = cEl.getAttribute("t");
                String val = "";
                if ("inlineStr".equals(type)) {
                    NodeList tList = cEl.getElementsByTagName("t");
                    if (tList.getLength() > 0) val = tList.item(0).getTextContent();
                } else if ("s".equals(type)) {
                    NodeList vList = cEl.getElementsByTagName("v");
                    if (vList.getLength() > 0) {
                        int sIdx = Integer.parseInt(vList.item(0).getTextContent().trim());
                        if (sIdx >= 0 && sIdx < sharedStrings.size()) val = sharedStrings.get(sIdx);
                    }
                } else {
                    NodeList vList = cEl.getElementsByTagName("v");
                    if (vList.getLength() > 0) {
                        val = vList.item(0).getTextContent();
                        if (val != null && val.endsWith(".0")) {
                            val = val.substring(0, val.length() - 2);
                        }
                    }
                }
                cols.set(idx, val != null ? val : "");
            }
            if (r > 0) csv.append("\r\n");
            for (int j = 0; j < cols.size(); j++) {
                if (j > 0) csv.append(",");
                csv.append(csvEscapeJava(cols.get(j)));
            }
        }
        return csv.toString();
    }

    private byte[] readAllBytes(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int len;
        while ((len = in.read(buf)) != -1) {
            bos.write(buf, 0, len);
        }
        return bos.toByteArray();
    }

    private String getDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{ android.provider.OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Exception ignored) { }
        String seg = uri.getLastPathSegment();
        return seg != null ? seg : "backup.json";
    }

    private void notifyDirectRestore(final String status, final String filename, final String content) {
        runOnUiThread(() -> {
            String js = "window.__onNativeBackupFileRead && window.__onNativeBackupFileRead("
                + JSONObject.quote(status != null ? status : "ERR") + ","
                + JSONObject.quote(filename != null ? filename : "") + ","
                + JSONObject.quote(content != null ? content : "")
                + ");";
            webView.evaluateJavascript(js, null);
        });
    }

    private void notifyFolderChanged(final String label) {
        runOnUiThread(() -> {
            String escaped = JSONObject.quote(label != null ? label : "");
            webView.evaluateJavascript(
                "window.__onBackupFolderPicked && window.__onBackupFolderPicked(" + escaped + ");",
                null
            );
        });
    }

    private void notifyImageFolderChanged(final String label) {
        runOnUiThread(() -> {
            String escaped = JSONObject.quote(label != null ? label : "");
            webView.evaluateJavascript(
                "window.__onImageFolderPicked && window.__onImageFolderPicked(" + escaped + ");",
                null
            );
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_REQ && filePathCallback != null) {
            Uri[] results = null;
            if (resultCode == Activity.RESULT_OK && data != null) {
                if (data.getData() != null) {
                    results = new Uri[]{ data.getData() };
                } else if (data.getClipData() != null && data.getClipData().getItemCount() > 0) {
                    int n = data.getClipData().getItemCount();
                    results = new Uri[n];
                    for (int i = 0; i < n; i++) {
                        results[i] = data.getClipData().getItemAt(i).getUri();
                    }
                }
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
            return;
        }
        if (requestCode == TREE_CHOOSER_REQ) {
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                Uri treeUri = data.getData();
                final int flags = data.getFlags()
                    & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                try {
                    getContentResolver().takePersistableUriPermission(
                        treeUri,
                        flags != 0 ? flags : (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    );
                } catch (Exception ignored) { }
                String label = formatTreeLabel(treeUri);
                getPrefs().edit()
                    .putString(KEY_TREE_URI, treeUri.toString())
                    .putString(KEY_TREE_LABEL, label)
                    .apply();
                notifyFolderChanged(label);
            }
            return;
        }
        if (requestCode == IMAGE_TREE_CHOOSER_REQ) {
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                Uri treeUri = data.getData();
                final int flags = data.getFlags()
                    & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                try {
                    getContentResolver().takePersistableUriPermission(
                        treeUri,
                        flags != 0 ? flags : (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    );
                } catch (Exception ignored) { }
                String label = formatTreeLabel(treeUri);
                getPrefs().edit()
                    .putString(KEY_IMAGE_TREE_URI, treeUri.toString())
                    .putString(KEY_IMAGE_TREE_LABEL, label)
                    .apply();
                notifyImageFolderChanged(label);
            }
            return;
        }
        if (requestCode == ZIP_TREE_CHOOSER_REQ) {
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                Uri pickedTree = data.getData();
                try {
                    getContentResolver().takePersistableUriPermission(
                        pickedTree,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    );
                } catch (Exception ignored) { }
                String label = formatTreeLabel(pickedTree);
                getPrefs().edit()
                    .putString(KEY_ZIP_TREE_URI, pickedTree.toString())
                    .putString(KEY_ZIP_TREE_LABEL, label)
                    .apply();
                new BackupBridge().notifyZipFolderChanged(label);
                new BackupBridge().runZipAndEmail(pendingZipEmail, pickedTree, label);
            } else {
                new BackupBridge().notifyZipEmailResult("CANCEL", 0, "");
            }
            return;
        }
        if (requestCode == ZIP_FOLDER_SAVE_REQ) {
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                Uri pickedTree = data.getData();
                try {
                    getContentResolver().takePersistableUriPermission(
                        pickedTree,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    );
                } catch (Exception ignored) { }
                String label = formatTreeLabel(pickedTree);
                getPrefs().edit()
                    .putString(KEY_ZIP_TREE_URI, pickedTree.toString())
                    .putString(KEY_ZIP_TREE_LABEL, label)
                    .apply();
                new BackupBridge().notifyZipFolderChanged(label);
            }
            return;
        }
        if (requestCode == DIRECT_RESTORE_REQ) {
            if (resultCode == Activity.RESULT_OK && data != null) {
                List<Uri> uris = new ArrayList<>();
                if (data.getClipData() != null) {
                    int cnt = data.getClipData().getItemCount();
                    for (int i = 0; i < cnt; i++) {
                        Uri u = data.getClipData().getItemAt(i).getUri();
                        if (u != null) uris.add(u);
                    }
                } else if (data.getData() != null) {
                    uris.add(data.getData());
                }
                final JSONArray batch = new JSONArray();
                for (Uri fileUri : uris) {
                    String name = getDisplayName(fileUri);
                    JSONObject item = new JSONObject();
                    try {
                        String text = readUriUtf8(fileUri);
                        item.put("status", "OK");
                        item.put("filename", name != null ? name : "");
                        item.put("content", text != null ? text : "");
                    } catch (Exception e) {
                        try {
                            item.put("status", "ERR");
                            item.put("filename", name != null ? name : "");
                            item.put("content", e.getMessage() != null ? e.getMessage() : "read_failed");
                        } catch (Exception ignored) { }
                    }
                    batch.put(item);
                }
                final String batchJson = batch.toString();
                runOnUiThread(() -> {
                    webView.evaluateJavascript(
                        "window.__onNativeBackupFilesRead && window.__onNativeBackupFilesRead(" + JSONObject.quote(batchJson) + ");",
                        null
                    );
                });
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onBackPressed() {
        if (webView != null) {
            webView.evaluateJavascript(
                "(function(){ return (window.__truckLogHandleBack && window.__truckLogHandleBack()) ? 'HANDLED' : 'PASS'; })();",
                value -> {
                    if (value != null && value.contains("HANDLED")) {
                        return;
                    }
                    runOnUiThread(() -> {
                        if (webView != null && webView.canGoBack()) {
                            webView.goBack();
                        } else {
                            MainActivity.super.onBackPressed();
                        }
                    });
                }
            );
            return;
        }
        super.onBackPressed();
    }

    public class BackupBridge {
        @JavascriptInterface
        public void exitApp() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    finishAndRemoveTask();
                } else {
                    finish();
                }
            });
        }

        @JavascriptInterface
        public String getBackupFolderLabel() {
            return getBackupFolderLabelForYear(null);
        }

        @JavascriptInterface
        public String getBackupFolderLabelForYear(String year) {
            String yrFolderFull = getYearBackupFolder(year);
            String yrDir = yrFolderFull.substring(yrFolderFull.lastIndexOf('/') + 1); // e.g. "2026년도"
            String saved = getPrefs().getString(KEY_TREE_LABEL, "");
            if (saved != null && !saved.isEmpty()) {
                String trimmed = saved.replaceAll("[/\\\\]+$", "");
                if (trimmed.matches(".*[/\\\\](19|20)\\d{2}(?:년도)?$")) {
                    // Single year folder pinned via SAF: show actual folder + hint so user knows it won't auto-switch
                    return trimmed + " (고정됨 · 상위 '작업일지백업' 선택 시 자동 전환)";
                }
                if (trimmed.endsWith("작업일지백업")) {
                    return trimmed + "/" + yrDir;
                }
                return trimmed + "/작업일지백업/" + yrDir;
            }
            return "Download/" + yrFolderFull;
        }

        @JavascriptInterface
        public void resetBackupFolder() {
            getPrefs().edit().remove(KEY_TREE_URI).remove(KEY_TREE_LABEL).apply();
            runOnUiThread(() -> {
                String next = getBackupFolderLabelForYear(null);
                webView.evaluateJavascript("if(window.__onBackupFolderPicked)window.__onBackupFolderPicked('');", null);
            });
        }

        @JavascriptInterface
        public void pickBackupFolder() {
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                            | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    );
                    Uri initialUri = getSavedTreeDocumentUri();
                    if (initialUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri);
                    }
                    startActivityForResult(intent, TREE_CHOOSER_REQ);
                } catch (Exception e) {
                    notifyFolderChanged("");
                }
            });
        }

        @JavascriptInterface
        public String getBackupEmail() {
            return getPrefs().getString(KEY_BACKUP_EMAIL, "");
        }

        @JavascriptInterface
        public void setBackupEmail(String email) {
            String clean = email == null ? "" : email.trim();
            getPrefs().edit().putString(KEY_BACKUP_EMAIL, clean).apply();
        }

        private Uri getSavedZipTreeUri() {
            String s = getPrefs().getString(KEY_ZIP_TREE_URI, null);
            if (s == null || s.isEmpty()) return null;
            try { return Uri.parse(s); } catch (Exception e) { return null; }
        }

        private void notifyZipFolderChanged(String label) {
            runOnUiThread(() -> {
                String safe = JSONObject.quote(label == null ? "" : label);
                webView.evaluateJavascript("if(window.__onZipFolderPicked)window.__onZipFolderPicked(" + safe + ");", null);
            });
        }

        @JavascriptInterface
        public String getZipFolderLabel() {
            return getPrefs().getString(KEY_ZIP_TREE_LABEL, "");
        }

        @JavascriptInterface
        public void pickZipFolder() {
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                            | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    );
                    Uri initialUri = getSavedZipTreeUri();
                    if (initialUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUriUsingTree(initialUri, DocumentsContract.getTreeDocumentId(initialUri)));
                    }
                    startActivityForResult(intent, ZIP_FOLDER_SAVE_REQ);
                } catch (Exception e) {
                    notifyZipFolderChanged("");
                }
            });
        }

        @JavascriptInterface
        public void zipAndEmailBackups(String toEmail) {
            final String targetEmail = (toEmail == null ? "" : toEmail.trim());
            // 1. Prefer explicitly saved ZIP folder (independent of save/backup path)
            Uri zipTree = getSavedZipTreeUri();
            String zipLabel = getPrefs().getString(KEY_ZIP_TREE_LABEL, "");
            if (zipTree != null) {
                runZipAndEmail(targetEmail, zipTree, zipLabel);
                return;
            }
            // 2. Otherwise use saved backup folder if it is not a single-year folder
            String savedLabel = getPrefs().getString(KEY_TREE_LABEL, "");
            Uri savedTree = getSavedTreeUri();
            boolean isSingleYear = savedLabel != null && savedLabel.matches(".*[/\\\\](19|20)\\d{2}(년도)?[/\\\\]?$");
            if (savedTree == null || isSingleYear) {
                pickFolderAndZipEmail(targetEmail);
                return;
            }
            runZipAndEmail(targetEmail, savedTree, savedLabel);
        }

        @JavascriptInterface
        public void pickFolderAndZipEmail(String toEmail) {
            final String targetEmail = (toEmail == null ? "" : toEmail.trim());
            pendingZipEmail = targetEmail;
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                            | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    );
                    Uri initialUri = getSavedTreeDocumentUri();
                    if (initialUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri);
                    }
                    startActivityForResult(intent, ZIP_TREE_CHOOSER_REQ);
                } catch (Exception e) {
                    notifyZipEmailResult("ERR:" + e.getMessage(), 0, "");
                }
            });
        }

        private void runZipAndEmail(String toEmail, Uri explicitTreeUri, String explicitLabel) {
            final String targetEmail = (toEmail == null ? "" : toEmail.trim());
            new Thread(() -> {
                try {
                    File outDir = new File(getCacheDir(), "shared_backups");
                    if (!outDir.exists() && !outDir.mkdirs()) {
                        notifyZipEmailResult("ERR:cache_dir_failed", 0, "");
                        return;
                    }
                    File[] oldFiles = outDir.listFiles();
                    if (oldFiles != null) {
                        for (File old : oldFiles) {
                            try { old.delete(); } catch (Exception ignored) { }
                        }
                    }
                    String today = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.KOREA).format(new java.util.Date());
                    String zipName = "차량운행일보_백업_" + today + ".zip";
                    File zipFile = new File(outDir, zipName);

                    int count = 0;
                    int treeFound = 0;
                    int mediaFound = 0;
                    int failedOpen = 0;
                    String lastErr = "";
                    String savedLabel = (explicitLabel != null && !explicitLabel.isEmpty()) ? explicitLabel : getPrefs().getString(KEY_TREE_LABEL, "");
                    java.util.Set<String> includedFolders = new java.util.TreeSet<>();
                    java.util.Set<String> usedEntries = new java.util.HashSet<>();
                    try (java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(new FileOutputStream(zipFile))) {
                        Uri treeUri = explicitTreeUri != null ? explicitTreeUri : getSavedTreeUri();
                        if (treeUri != null) {
                            try {
                                ContentResolver resolver = getContentResolver();
                                String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
                                // Find "작업일지백업" recursively up to depth 4 under the configured folder.
                                // If found, zip that folder and all of its subfolders; otherwise zip the configured folder itself.
                                String targetDocId = treeDocId;
                                String subBackupId = findChildDirRecursive(resolver, treeUri, treeDocId, "작업일지백업", 0);
                                if (subBackupId != null && !subBackupId.isEmpty()) {
                                    targetDocId = subBackupId;
                                }
                                List<JSONObject> docs = new ArrayList<>();
                                collectAllDocsForZip(resolver, treeUri, targetDocId, "", 0, docs);
                                treeFound = docs.size();
                                byte[] buf = new byte[8192];
                                for (JSONObject d : docs) {
                                    boolean isDir = d.optBoolean("isDir", false);
                                    String name = d.optString("name", "");
                                    String folder = d.optString("folder", "");
                                    String uriStr = d.optString("uri", "");
                                    if (isDir) {
                                        if (folder.isEmpty()) continue;
                                        includedFolders.add(folder);
                                        String dirEntry = folder.startsWith("작업일지백업/") ? folder : ("작업일지백업/" + folder);
                                        if (!dirEntry.endsWith("/")) dirEntry += "/";
                                        if (!usedEntries.contains(dirEntry)) {
                                            try {
                                                zos.putNextEntry(new java.util.zip.ZipEntry(dirEntry));
                                                zos.closeEntry();
                                                usedEntries.add(dirEntry);
                                            } catch (Exception ignored) { }
                                        }
                                        continue;
                                    }
                                    if (name.isEmpty() || uriStr.isEmpty()) continue;
                                    if (!folder.isEmpty()) includedFolders.add(folder);
                                    String innerPath = folder.isEmpty() ? name : (folder + "/" + name);
                                    String entryName = innerPath.startsWith("작업일지백업/") ? innerPath : ("작업일지백업/" + innerPath);
                                    while (usedEntries.contains(entryName)) {
                                        entryName = "dup_" + count + "_" + entryName;
                                    }
                                    try (InputStream in = resolver.openInputStream(Uri.parse(uriStr))) {
                                        if (in == null) { failedOpen++; continue; }
                                        zos.putNextEntry(new java.util.zip.ZipEntry(entryName));
                                        int n;
                                        while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                                        zos.closeEntry();
                                        usedEntries.add(entryName);
                                        count++;
                                    } catch (Exception ex) {
                                        failedOpen++;
                                        lastErr = ex.getClass().getSimpleName() + ":" + ex.getMessage();
                                    }
                                }
                            } catch (Exception ex) {
                                lastErr = "tree:" + ex.getClass().getSimpleName() + ":" + ex.getMessage();
                            }
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            try {
                                ContentResolver resolver = getContentResolver();
                                String[] proj = new String[]{
                                    MediaStore.Downloads._ID,
                                    MediaStore.Downloads.DISPLAY_NAME,
                                    MediaStore.Downloads.RELATIVE_PATH
                                };
                                byte[] buf = new byte[8192];
                                try (Cursor c = resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, proj, null, null, MediaStore.Downloads.DATE_MODIFIED + " DESC")) {
                                    if (c != null) {
                                        while (c.moveToNext()) {
                                            long id = c.getLong(0);
                                            String name = c.getString(1);
                                            String rel = c.getString(2);
                                            if (name == null || rel == null) continue;
                                            if (!rel.contains("작업일지백업")) continue;
                                            mediaFound++;
                                            String cleanRel = rel.replace(Environment.DIRECTORY_DOWNLOADS + "/", "");
                                            if (cleanRel.endsWith("/")) cleanRel = cleanRel.substring(0, cleanRel.length() - 1);
                                            int idx = cleanRel.indexOf("작업일지백업");
                                            String zipRel = idx >= 0 ? cleanRel.substring(idx) : ("작업일지백업/" + cleanRel);
                                            if (zipRel.length() > "작업일지백업/".length()) {
                                                includedFolders.add(zipRel.substring("작업일지백업/".length()));
                                            }
                                            String entryName = zipRel + "/" + name;
                                            while (usedEntries.contains(entryName)) {
                                                entryName = "dup_" + count + "_" + entryName;
                                            }
                                            Uri u = Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, String.valueOf(id));
                                            try (InputStream in = resolver.openInputStream(u)) {
                                                if (in == null) { failedOpen++; continue; }
                                                zos.putNextEntry(new java.util.zip.ZipEntry(entryName));
                                                int n;
                                                while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                                                zos.closeEntry();
                                                usedEntries.add(entryName);
                                                count++;
                                            } catch (Exception ex) {
                                                failedOpen++;
                                                lastErr = ex.getClass().getSimpleName() + ":" + ex.getMessage();
                                            }
                                        }
                                    }
                                }
                            } catch (Exception ex) {
                                lastErr = "media:" + ex.getClass().getSimpleName() + ":" + ex.getMessage();
                            }
                        } else if (count == 0 && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                            File root = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), SUB_FOLDER);
                            count = addDirToZip(zos, root, "작업일지백업", usedEntries);
                        }
                    }

                    if (count == 0 || !zipFile.exists() || zipFile.length() == 0) {
                        String diag = "ERR:no_files|폴더=" + (savedLabel == null || savedLabel.isEmpty() ? "기본경로" : savedLabel)
                            + "|지정폴더=" + treeFound + "건|Download=" + mediaFound + "건"
                            + (failedOpen > 0 ? "|실패=" + failedOpen + "건" : "")
                            + (lastErr.isEmpty() ? "" : "|원인=" + lastErr);
                        notifyZipEmailResult(diag, 0, "");
                        return;
                    }

                    final int fileCount = count;
                    final String folderSummary = includedFolders.isEmpty() ? "" : android.text.TextUtils.join(", ", includedFolders);
                    final String okStatus = folderSummary.isEmpty() ? "OK" : ("OK|" + folderSummary);
                    final Uri contentUri = Uri.parse("content://" + ZipShareProvider.AUTHORITY + "/" + Uri.encode(zipName));
                    runOnUiThread(() -> {
                        try {
                            String[] emailArr = new String[0];
                            if (!targetEmail.isEmpty()) {
                                String[] parts = targetEmail.split("[,;\\s]+");
                                List<String> valid = new ArrayList<>();
                                for (String p : parts) {
                                    String t = p == null ? "" : p.trim();
                                    if (!t.isEmpty()) valid.add(t);
                                }
                                emailArr = valid.toArray(new String[0]);
                            }
                            String subject = "[차량 운행 일보] 백업 파일 (" + today + ")";
                            String body = "차량 운행 일보 백업 파일 " + fileCount + "건을 압축해 첨부합니다.";
                            android.content.ClipData clip = android.content.ClipData.newRawUri(zipName, contentUri);

                            // Prefer Gmail directly so recipient + subject + ZIP attachment open in Gmail
                            Intent gmailIntent = new Intent(Intent.ACTION_SEND);
                            gmailIntent.setType("application/zip");
                            gmailIntent.setPackage("com.google.android.gm");
                            if (emailArr.length > 0) {
                                gmailIntent.putExtra(Intent.EXTRA_EMAIL, emailArr);
                            }
                            gmailIntent.putExtra(Intent.EXTRA_SUBJECT, subject);
                            gmailIntent.putExtra(Intent.EXTRA_TEXT, body);
                            gmailIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
                            gmailIntent.setClipData(clip);
                            gmailIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

                            android.content.pm.PackageManager pm = getPackageManager();
                            if (gmailIntent.resolveActivity(pm) != null) {
                                try {
                                    grantUriPermission("com.google.android.gm", contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                } catch (Exception ignored) { }
                                startActivity(gmailIntent);
                                notifyZipEmailResult(okStatus, fileCount, zipName);
                                return;
                            }

                            java.util.Set<String> mailPackages = new java.util.HashSet<>();
                            Intent mailProbe = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"));
                            List<android.content.pm.ResolveInfo> mailApps = pm.queryIntentActivities(mailProbe, 0);
                            if (mailApps != null) {
                                for (android.content.pm.ResolveInfo ri : mailApps) {
                                    if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                                        mailPackages.add(ri.activityInfo.packageName);
                                    }
                                }
                            }

                            List<Intent> targeted = new ArrayList<>();
                            if (!mailPackages.isEmpty()) {
                                Intent sendProbe = new Intent(Intent.ACTION_SEND);
                                sendProbe.setType("application/zip");
                                List<android.content.pm.ResolveInfo> sendApps = pm.queryIntentActivities(sendProbe, 0);
                                java.util.Set<String> seenComp = new java.util.HashSet<>();
                                if (sendApps != null) {
                                    for (android.content.pm.ResolveInfo ri : sendApps) {
                                        if (ri.activityInfo == null) continue;
                                        String pkg = ri.activityInfo.packageName;
                                        String cls = ri.activityInfo.name;
                                        if (pkg == null || cls == null || !mailPackages.contains(pkg)) continue;
                                        String key = pkg + "/" + cls;
                                        if (seenComp.contains(key)) continue;
                                        seenComp.add(key);

                                        Intent mailIntent = new Intent(Intent.ACTION_SEND);
                                        mailIntent.setType("application/zip");
                                        mailIntent.setClassName(pkg, cls);
                                        if (emailArr.length > 0) {
                                            mailIntent.putExtra(Intent.EXTRA_EMAIL, emailArr);
                                        }
                                        mailIntent.putExtra(Intent.EXTRA_SUBJECT, subject);
                                        mailIntent.putExtra(Intent.EXTRA_TEXT, body);
                                        mailIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
                                        mailIntent.setClipData(clip);
                                        mailIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                        try {
                                            grantUriPermission(pkg, contentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                        } catch (Exception ignored) { }
                                        targeted.add(mailIntent);
                                    }
                                }
                            }

                            if (targeted.size() == 1) {
                                startActivity(targeted.get(0));
                            } else if (targeted.size() > 1) {
                                Intent first = targeted.remove(0);
                                Intent chooser = Intent.createChooser(first, "보낼 메일 앱 선택");
                                chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, targeted.toArray(new Intent[0]));
                                chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                startActivity(chooser);
                            } else {
                                Intent fallback = new Intent(Intent.ACTION_SEND);
                                fallback.setType("application/zip");
                                if (emailArr.length > 0) {
                                    fallback.putExtra(Intent.EXTRA_EMAIL, emailArr);
                                }
                                fallback.putExtra(Intent.EXTRA_SUBJECT, subject);
                                fallback.putExtra(Intent.EXTRA_TEXT, body);
                                fallback.putExtra(Intent.EXTRA_STREAM, contentUri);
                                fallback.setClipData(clip);
                                fallback.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                startActivity(Intent.createChooser(fallback, "등록된 이메일로 백업 ZIP 보내기"));
                            }
                            notifyZipEmailResult(okStatus, fileCount, zipName);
                        } catch (Exception e) {
                            notifyZipEmailResult("ERR:" + e.getMessage(), fileCount, zipName);
                        }
                    });
                } catch (Exception e) {
                    notifyZipEmailResult("ERR:" + e.getMessage(), 0, "");
                }
            }).start();
        }

        private int addDirToZip(java.util.zip.ZipOutputStream zos, File dir, String prefix, java.util.Set<String> usedEntries) {
            if (dir == null || !dir.exists()) return 0;
            File[] files = dir.listFiles();
            if (files == null) return 0;
            int cnt = 0;
            byte[] buf = new byte[8192];
            for (File f : files) {
                if (f.isDirectory()) {
                    String np = prefix.isEmpty() ? f.getName() : (prefix + "/" + f.getName());
                    cnt += addDirToZip(zos, f, np, usedEntries);
                } else {
                    String lower = f.getName().toLowerCase();
                    if (!lower.endsWith(".xlsx") && !lower.endsWith(".json")) continue;
                    String entryName = prefix.isEmpty() ? f.getName() : (prefix + "/" + f.getName());
                    if (usedEntries.contains(entryName)) entryName = cnt + "_" + entryName;
                    usedEntries.add(entryName);
                    try (InputStream in = new java.io.FileInputStream(f)) {
                        zos.putNextEntry(new java.util.zip.ZipEntry(entryName));
                        int n;
                        while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                        zos.closeEntry();
                        cnt++;
                    } catch (Exception ignored) { }
                }
            }
            return cnt;
        }

        private void notifyZipEmailResult(String status, int count, String zipName) {
            runOnUiThread(() -> {
                String safeStatus = JSONObject.quote(status == null ? "" : status);
                String safeZip = JSONObject.quote(zipName == null ? "" : zipName);
                String js = "if(window.__onZipEmailDone)window.__onZipEmailDone(" + safeStatus + "," + count + "," + safeZip + ");";
                webView.evaluateJavascript(js, null);
            });
        }

        @JavascriptInterface
        public void clearBackupFolder() {
            getPrefs().edit().remove(KEY_TREE_URI).remove(KEY_TREE_LABEL).apply();
            notifyFolderChanged("");
        }

        @JavascriptInterface
        public String getImageFolderLabel() {
            String saved = getPrefs().getString(KEY_IMAGE_TREE_LABEL, "");
            if (saved != null && !saved.isEmpty()) {
                String[] ym = extractYearMonthParts(null);
                return saved + "/" + ym[0] + "년도/" + ym[1] + "월";
            }
            return "Download/" + getYearMonthImageFolder(null);
        }

        @JavascriptInterface
        public String getImageFolderLabelForMonth(String month) {
            String saved = getPrefs().getString(KEY_IMAGE_TREE_LABEL, "");
            if (saved != null && !saved.isEmpty()) {
                String[] ym = extractYearMonthParts(month);
                return saved + "/" + ym[0] + "년도/" + ym[1] + "월";
            }
            return "Download/" + getYearMonthImageFolder(month);
        }

        @JavascriptInterface
        public void pickImageFolder() {
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                            | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    );
                    Uri initialUri = getSavedImageTreeDocumentUri();
                    if (initialUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri);
                    }
                    startActivityForResult(intent, IMAGE_TREE_CHOOSER_REQ);
                } catch (Exception e) {
                    notifyImageFolderChanged("");
                }
            });
        }

        @JavascriptInterface
        public void clearImageFolder() {
            getPrefs().edit().remove(KEY_IMAGE_TREE_URI).remove(KEY_IMAGE_TREE_LABEL).apply();
            notifyImageFolderChanged("");
        }

        private String findChildDirRecursive(ContentResolver resolver, Uri treeUri, String parentDocId, String targetName, int depth) {
            if (depth > 4) return null;
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId);
            String[] projection = new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            };
            List<String> subDirIds = new ArrayList<>();
            try (Cursor c = resolver.query(childrenUri, projection, null, null, null)) {
                if (c == null) return null;
                while (c.moveToNext()) {
                    String docId = c.getString(0);
                    String name = c.getString(1);
                    String mime = c.getString(2);
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        if (targetName.equals(name)) return docId;
                        if (docId != null) subDirIds.add(docId);
                    }
                }
            } catch (Exception ignored) { }
            for (String subId : subDirIds) {
                String found = findChildDirRecursive(resolver, treeUri, subId, targetName, depth + 1);
                if (found != null) return found;
            }
            return null;
        }

        private void collectAllDocsForZip(ContentResolver resolver, Uri treeUri, String parentDocId, String relFolder, int depth, List<JSONObject> out) {
            if (depth > 12) return;
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId);
            String[] projection = new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            };
            try (Cursor c = resolver.query(childrenUri, projection, null, null, null)) {
                if (c == null) return;
                while (c.moveToNext()) {
                    String docId = c.getString(0);
                    String name = c.getString(1);
                    long mod = c.getLong(2);
                    String mime = c.getString(3);
                    if (name == null) continue;
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        String nextFolder = relFolder.isEmpty() ? name : (relFolder + "/" + name);
                        JSONObject dirObj = new JSONObject();
                        dirObj.put("isDir", true);
                        dirObj.put("folder", nextFolder);
                        out.add(dirObj);
                        collectAllDocsForZip(resolver, treeUri, docId, nextFolder, depth + 1, out);
                    } else {
                        Uri fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                        JSONObject obj = new JSONObject();
                        obj.put("name", name);
                        obj.put("uri", fileUri.toString());
                        obj.put("modified", mod);
                        obj.put("folder", relFolder);
                        out.add(obj);
                    }
                }
            } catch (Exception ignored) { }
        }

        private void collectBackupDocs(ContentResolver resolver, Uri treeUri, String parentDocId, String relFolder, int depth, List<JSONObject> out) {
            if (depth > 2) return;
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId);
            String[] projection = new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            };
            try (Cursor c = resolver.query(childrenUri, projection, null, null, null)) {
                if (c == null) return;
                while (c.moveToNext()) {
                    String docId = c.getString(0);
                    String name = c.getString(1);
                    long mod = c.getLong(2);
                    String mime = c.getString(3);
                    if (name == null) continue;
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        String nextFolder = relFolder.isEmpty() ? name : (relFolder + "/" + name);
                        collectBackupDocs(resolver, treeUri, docId, nextFolder, depth + 1, out);
                    } else {
                        String lower = name.toLowerCase();
                        if (lower.endsWith(".xlsx") || lower.endsWith(".json")) {
                            Uri fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                            JSONObject obj = new JSONObject();
                            obj.put("name", name);
                            obj.put("uri", fileUri.toString());
                            obj.put("modified", mod);
                            obj.put("folder", relFolder);
                            out.add(obj);
                        }
                    }
                }
            } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public String listBackupFiles() {
            JSONArray arr = new JSONArray();
            Uri treeUri = getSavedTreeUri();
            if (treeUri != null) {
                try {
                    ContentResolver resolver = getContentResolver();
                    String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
                    List<JSONObject> items = new ArrayList<>();
                    collectBackupDocs(resolver, treeUri, treeDocId, "", 0, items);
                    items.sort((a, b) -> Long.compare(b.optLong("modified", 0L), a.optLong("modified", 0L)));
                    for (JSONObject o : items) arr.put(o);
                    return arr.toString();
                } catch (Exception ignored) { }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    ContentResolver resolver = getContentResolver();
                    String[] projection = new String[]{
                        MediaStore.Downloads._ID,
                        MediaStore.Downloads.DISPLAY_NAME,
                        MediaStore.Downloads.DATE_MODIFIED,
                        MediaStore.Downloads.RELATIVE_PATH
                    };
                    String selection = MediaStore.Downloads.DISPLAY_NAME + " LIKE ? OR " + MediaStore.Downloads.DISPLAY_NAME + " LIKE ?";
                    String[] args = new String[]{ "%.xlsx", "%.json" };
                    try (Cursor c = resolver.query(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        projection,
                        selection,
                        args,
                        MediaStore.Downloads.DATE_MODIFIED + " DESC"
                    )) {
                        if (c != null) {
                            while (c.moveToNext()) {
                                long id = c.getLong(0);
                                String name = c.getString(1);
                                long mod = c.getLong(2) * 1000L;
                                String relPath = c.getString(3);
                                Uri fileUri = Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, String.valueOf(id));
                                JSONObject obj = new JSONObject();
                                obj.put("name", name);
                                obj.put("uri", fileUri.toString());
                                obj.put("modified", mod);
                                obj.put("folder", relPath != null ? relPath : "");
                                arr.put(obj);
                            }
                        }
                    }
                } catch (Exception ignored) { }
            }
            return arr.toString();
        }

        @JavascriptInterface
        public void openBackupFilePicker() {
            runOnUiThread(() -> {
                Uri initialUri = getSavedTreeDocumentUri();
                try {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("*/*");
                    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    if (initialUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri);
                    }
                    startActivityForResult(intent, DIRECT_RESTORE_REQ);
                } catch (Exception e1) {
                    try {
                        Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                        fallback.addCategory(Intent.CATEGORY_OPENABLE);
                        fallback.setType("*/*");
                        fallback.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                        startActivityForResult(Intent.createChooser(fallback, "백업 파일 선택"), DIRECT_RESTORE_REQ);
                    } catch (Exception e2) {
                        notifyDirectRestore("ERR", "", "picker_failed: " + e2.getMessage());
                    }
                }
            });
        }

        @JavascriptInterface
        public String parseXlsxBase64(String b64, String filename) {
            try {
                byte[] raw = Base64.decode(b64, Base64.DEFAULT);
                return "OK:" + xlsxBytesToAppJsonOrCsv(raw, filename);
            } catch (Exception e) {
                return "ERR:" + e.getMessage();
            }
        }

        @JavascriptInterface
        public String readBackupFile(String uriString) {
            try {
                Uri uri = Uri.parse(uriString);
                return "OK:" + readUriUtf8(uri);
            } catch (Exception e) {
                return "ERR:" + e.getMessage();
            }
        }

        @JavascriptInterface
        public String saveTextOverwrite(String filename, String content, String mimeType, String keepMonth) {
            try {
                byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
                String mime = mimeType != null ? mimeType : "application/json";
                Uri treeUri = getSavedTreeUri();
                if (treeUri != null) {
                    String treeRes = writeBytesToTreeOverwrite(treeUri, filename, mime, bytes, keepMonth);
                    return (treeRes != null) ? treeRes : "ERR:custom_folder_write_failed";
                }
                String __yrFolder1 = getYearBackupFolder((keepMonth != null && !keepMonth.isEmpty()) ? keepMonth : filename);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Uri existing = findExistingDownloadUri(__yrFolder1, filename);
                    if (existing != null && overwriteDownloadUri(existing, bytes)) {
                        return "OK:Download/" + __yrFolder1 + "/" + filename;
                    }
                    cleanupDownloadsByName(__yrFolder1, filename, keepMonth);
                    ContentResolver resolver = getContentResolver();
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
                    values.put(MediaStore.Downloads.MIME_TYPE, mime);
                    values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + __yrFolder1);
                    Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) return "ERR:insert_failed";
                    try (OutputStream out = resolver.openOutputStream(uri)) {
                        if (out == null) return "ERR:open_failed";
                        out.write(bytes);
                        out.flush();
                    }
                    return "OK:Download/" + __yrFolder1 + "/" + filename;
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), getYearBackupFolder((keepMonth != null && !keepMonth.isEmpty()) ? keepMonth : filename));
                    if (!dir.exists() && !dir.mkdirs()) return "ERR:mkdir_failed";
                    File f = new File(dir, filename);
                    try (FileOutputStream fos = new FileOutputStream(f)) {
                        fos.write(bytes);
                        fos.flush();
                    }
                    return "OK:" + f.getAbsolutePath();
                }
            } catch (Exception e) {
                return "ERR:" + e.getMessage();
            }
        }

        @JavascriptInterface
        public String saveText(String filename, String content, String mimeType) {
            try {
                byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
                Uri treeUri = getSavedTreeUri();
                if (treeUri != null) {
                    String treeRes = writeBytesToTreeOverwrite(treeUri, filename, mimeType, bytes, null);
                    return (treeRes != null) ? treeRes : "ERR:custom_folder_write_failed";
                }
                cleanupDownloadsByName(SUB_FOLDER, filename);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentResolver resolver = getContentResolver();
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
                    values.put(MediaStore.Downloads.MIME_TYPE, mimeType != null ? mimeType : "application/octet-stream");
                    String __yrFolder2 = getYearBackupFolder(filename);
                    values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + __yrFolder2);
                    Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) return "ERR:insert_failed";
                    try (OutputStream out = resolver.openOutputStream(uri)) {
                        if (out == null) return "ERR:open_failed";
                        out.write(bytes);
                        out.flush();
                    }
                    return "OK:Download/" + __yrFolder2 + "/" + filename;
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), getYearBackupFolder(filename));
                    if (!dir.exists() && !dir.mkdirs()) return "ERR:mkdir_failed";
                    File f = new File(dir, filename);
                    try (FileOutputStream out = new FileOutputStream(f)) {
                        out.write(bytes);
                        out.flush();
                    }
                    return "OK:" + f.getAbsolutePath();
                }
            } catch (Exception e) {
                return "ERR:" + e.getMessage();
            }
        }

        @JavascriptInterface
        public String saveBytesOverwrite(String filename, String dataUrlOrBase64, String mimeType, String keepMonth) {
            try {
                String safeName = (filename == null || filename.trim().isEmpty()) ? "작업일지.xlsx" : filename.trim();
                String b64 = dataUrlOrBase64 == null ? "" : dataUrlOrBase64;
                int comma = b64.indexOf(',');
                if (comma >= 0) b64 = b64.substring(comma + 1);
                byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                String mime = (mimeType == null || mimeType.isEmpty()) ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" : mimeType;

                Uri treeUri = getSavedTreeUri();
                if (treeUri != null) {
                    String saved = writeBytesToTreeOverwrite(treeUri, safeName, mime, bytes, keepMonth);
                    return (saved != null) ? saved : "ERR:custom_folder_write_failed";
                }
                String __yrFolder3 = getYearBackupFolder((keepMonth != null && !keepMonth.isEmpty()) ? keepMonth : safeName);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Uri existing = findExistingDownloadUri(__yrFolder3, safeName);
                    if (existing != null && overwriteDownloadUri(existing, bytes)) {
                        return "OK:Download/" + __yrFolder3 + "/" + safeName;
                    }
                    cleanupDownloadsXlsx(safeName, keepMonth);
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, safeName);
                    values.put(MediaStore.Downloads.MIME_TYPE, mime);
                    values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + __yrFolder3);
                    values.put(MediaStore.Downloads.IS_PENDING, 1);

                    ContentResolver resolver = getContentResolver();
                    Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) return "ERR:insert_failed";
                    try (OutputStream out = resolver.openOutputStream(uri)) {
                        if (out == null) return "ERR:stream_null";
                        out.write(bytes);
                        out.flush();
                    }
                    values.clear();
                    values.put(MediaStore.Downloads.IS_PENDING, 0);
                    resolver.update(uri, values, null, null);
                    return "OK:Download/" + __yrFolder3 + "/" + safeName;
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), getYearBackupFolder((keepMonth != null && !keepMonth.isEmpty()) ? keepMonth : safeName));
                    if (!dir.exists()) dir.mkdirs();
                    File outFile = new File(dir, safeName);
                    try (FileOutputStream fos = new FileOutputStream(outFile)) {
                        fos.write(bytes);
                        fos.flush();
                    }
                    return "OK:" + outFile.getAbsolutePath();
                }
            } catch (Exception e) {
                return "ERR:" + e.getMessage();
            }
        }

        @JavascriptInterface
        public String saveBytesBase64(String filename, String dataUrlOrBase64, String mimeType) {
            try {
                String b64 = dataUrlOrBase64;
                int comma = b64.indexOf(',');
                if (comma >= 0) {
                    b64 = b64.substring(comma + 1);
                }
                byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                String mime = mimeType != null ? mimeType : "application/octet-stream";
                Uri treeUri = getSavedTreeUri();
                if (treeUri != null) {
                    String treeRes = writeBytesToTreeOverwrite(treeUri, filename, mime, bytes, null);
                    return (treeRes != null) ? treeRes : "ERR:custom_folder_write_failed";
                }
                cleanupDownloadsByName(SUB_FOLDER, filename);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentResolver resolver = getContentResolver();
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
                    values.put(MediaStore.Downloads.MIME_TYPE, mime);
                    String __yrFolder4 = getYearBackupFolder(filename);
                    values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + __yrFolder4);
                    Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) return "ERR:insert_failed";
                    try (OutputStream out = resolver.openOutputStream(uri)) {
                        if (out == null) return "ERR:open_failed";
                        out.write(bytes);
                        out.flush();
                    }
                    return "OK:Download/" + __yrFolder4 + "/" + filename;
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), getYearBackupFolder(filename));
                    if (!dir.exists() && !dir.mkdirs()) return "ERR:mkdir_failed";
                    File f = new File(dir, filename);
                    try (FileOutputStream out = new FileOutputStream(f)) {
                        out.write(bytes);
                        out.flush();
                    }
                    return "OK:" + f.getAbsolutePath();
                }
            } catch (Exception e) {
                return "ERR:" + e.getMessage();
            }
        }

        @JavascriptInterface
        public String saveImageBase64(String filename, String dataUrlOrBase64) {
            try {
                String b64 = dataUrlOrBase64;
                int comma = b64.indexOf(',');
                if (comma >= 0) {
                    b64 = b64.substring(comma + 1);
                }
                byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                Uri imgTreeUri = getSavedImageTreeUri();
                if (imgTreeUri != null) {
                    String treeRes = writeImageToTreeOverwrite(imgTreeUri, filename, "image/jpeg", bytes);
                    return (treeRes != null) ? treeRes : "ERR:custom_image_folder_write_failed";
                }
                String imgFolder = getYearMonthImageFolder(filename);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Uri existing = findExistingDownloadUri(imgFolder, filename);
                    if (existing != null && overwriteDownloadUri(existing, bytes)) {
                        cleanupImageDuplicates(imgFolder, filename, existing);
                        return "OK:Download/" + imgFolder + "/" + filename;
                    }
                    cleanupImageDuplicates(imgFolder, filename, null);
                    ContentResolver resolver = getContentResolver();
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
                    values.put(MediaStore.Downloads.MIME_TYPE, "image/jpeg");
                    values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + imgFolder);
                    Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) return "ERR:insert_failed";
                    try (OutputStream out = resolver.openOutputStream(uri)) {
                        if (out == null) return "ERR:open_failed";
                        out.write(bytes);
                        out.flush();
                    }
                    return "OK:Download/" + imgFolder + "/" + filename;
                } else {
                    cleanupImageDuplicates(imgFolder, filename, null);
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), imgFolder);
                    if (!dir.exists() && !dir.mkdirs()) return "ERR:mkdir_failed";
                    File f = new File(dir, filename);
                    try (FileOutputStream out = new FileOutputStream(f)) {
                        out.write(bytes);
                        out.flush();
                    }
                    return "OK:" + f.getAbsolutePath();
                }
            } catch (Exception e) {
                return "ERR:" + e.getMessage();
            }
        }
    }
}
