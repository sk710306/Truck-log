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
    private static final String SUB_FOLDER = "운송/작업일지백업";
    private static final String IMAGE_SUB_FOLDER = "운송/이미지";
    private static final String PREFS_NAME = "trucklog_prefs";
    private static final String KEY_TREE_URI = "backup_tree_uri";
    private static final String KEY_TREE_LABEL = "backup_tree_label";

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

    private String extractMonthFromBackupName(String name) {
        if (name == null) return null;
        String lower = name.toLowerCase();
        if (!name.startsWith("작업일지_") || !(lower.endsWith(".xlsx") || lower.endsWith(".json"))) return null;
        // New format: 작업일지_차량번호_YYYYMMDD_HHMM.(xlsx|json)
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
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId);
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
            for (Uri u : toDelete) {
                try { DocumentsContract.deleteDocument(resolver, u); } catch (Exception ignored) { }
            }
            return writeBytesToTree(treeUri, filename, mimeType, bytes);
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
                    : MediaStore.Downloads.DISPLAY_NAME + " = ?";
                String[] args = (keepMonth != null && isJson)
                    ? new String[]{ "작업일지_%.json" }
                    : new String[]{ filename };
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
                            if (rel == null || !rel.contains(SUB_FOLDER)) continue;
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
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), SUB_FOLDER);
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
            return xlsxBytesToCsv(raw);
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
        if (requestCode == DIRECT_RESTORE_REQ) {
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                Uri fileUri = data.getData();
                String name = getDisplayName(fileUri);
                try {
                    String text = readUriUtf8(fileUri);
                    notifyDirectRestore("OK", name, text);
                } catch (Exception e) {
                    notifyDirectRestore("ERR", name, e.getMessage() != null ? e.getMessage() : "read_failed");
                }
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
            return getPrefs().getString(KEY_TREE_LABEL, "");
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
        public void clearBackupFolder() {
            getPrefs().edit().remove(KEY_TREE_URI).remove(KEY_TREE_LABEL).apply();
            notifyFolderChanged("");
        }

        @JavascriptInterface
        public String listBackupFiles() {
            JSONArray arr = new JSONArray();
            Uri treeUri = getSavedTreeUri();
            if (treeUri != null) {
                try {
                    ContentResolver resolver = getContentResolver();
                    String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
                    Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId);
                    String[] projection = new String[]{
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED
                    };
                    try (Cursor c = resolver.query(childrenUri, projection, null, null, null)) {
                        if (c != null) {
                            while (c.moveToNext()) {
                                String docId = c.getString(0);
                                String name = c.getString(1);
                                long mod = c.getLong(2);
                                if (name != null) {
                                    String lower = name.toLowerCase();
                                    if (lower.endsWith(".xlsx") || lower.endsWith(".json")) {
                                        Uri fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                                        JSONObject obj = new JSONObject();
                                        obj.put("name", name);
                                        obj.put("uri", fileUri.toString());
                                        obj.put("modified", mod);
                                        arr.put(obj);
                                    }
                                }
                            }
                        }
                    }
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
                                Uri fileUri = Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, String.valueOf(id));
                                JSONObject obj = new JSONObject();
                                obj.put("name", name);
                                obj.put("uri", fileUri.toString());
                                obj.put("modified", mod);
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
                    if (initialUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri);
                    }
                    startActivityForResult(intent, DIRECT_RESTORE_REQ);
                } catch (Exception e1) {
                    try {
                        Intent fallback = new Intent(Intent.ACTION_GET_CONTENT);
                        fallback.addCategory(Intent.CATEGORY_OPENABLE);
                        fallback.setType("*/*");
                        startActivityForResult(Intent.createChooser(fallback, "백업 파일 선택"), DIRECT_RESTORE_REQ);
                    } catch (Exception e2) {
                        notifyDirectRestore("ERR", "", "picker_failed: " + e2.getMessage());
                    }
                }
            });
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
                    if (treeRes != null) return treeRes;
                }
                cleanupDownloadsByName(SUB_FOLDER, filename, keepMonth);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentResolver resolver = getContentResolver();
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
                    values.put(MediaStore.Downloads.MIME_TYPE, mime);
                    values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + SUB_FOLDER);
                    Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) return "ERR:insert_failed";
                    try (OutputStream out = resolver.openOutputStream(uri)) {
                        if (out == null) return "ERR:open_failed";
                        out.write(bytes);
                        out.flush();
                    }
                    return "OK:Download/" + SUB_FOLDER + "/" + filename;
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), SUB_FOLDER);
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
                    if (treeRes != null) return treeRes;
                }
                cleanupDownloadsByName(SUB_FOLDER, filename);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentResolver resolver = getContentResolver();
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
                    values.put(MediaStore.Downloads.MIME_TYPE, mimeType != null ? mimeType : "application/octet-stream");
                    values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + SUB_FOLDER);
                    Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) return "ERR:insert_failed";
                    try (OutputStream out = resolver.openOutputStream(uri)) {
                        if (out == null) return "ERR:open_failed";
                        out.write(bytes);
                        out.flush();
                    }
                    return "OK:Download/" + SUB_FOLDER + "/" + filename;
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), SUB_FOLDER);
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
                    if (saved != null) return saved;
                }
                cleanupDownloadsXlsx(safeName, keepMonth);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, safeName);
                    values.put(MediaStore.Downloads.MIME_TYPE, mime);
                    values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + SUB_FOLDER);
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
                    return "OK:Download/" + SUB_FOLDER + "/" + safeName;
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), SUB_FOLDER);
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
                    if (treeRes != null) return treeRes;
                }
                cleanupDownloadsByName(SUB_FOLDER, filename);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentResolver resolver = getContentResolver();
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
                    values.put(MediaStore.Downloads.MIME_TYPE, mime);
                    values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + SUB_FOLDER);
                    Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) return "ERR:insert_failed";
                    try (OutputStream out = resolver.openOutputStream(uri)) {
                        if (out == null) return "ERR:open_failed";
                        out.write(bytes);
                        out.flush();
                    }
                    return "OK:Download/" + SUB_FOLDER + "/" + filename;
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), SUB_FOLDER);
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
                cleanupDownloadsByName(IMAGE_SUB_FOLDER, filename);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ContentResolver resolver = getContentResolver();
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME, filename);
                    values.put(MediaStore.Downloads.MIME_TYPE, "image/jpeg");
                    values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + IMAGE_SUB_FOLDER);
                    Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                    if (uri == null) return "ERR:insert_failed";
                    try (OutputStream out = resolver.openOutputStream(uri)) {
                        if (out == null) return "ERR:open_failed";
                        out.write(bytes);
                        out.flush();
                    }
                    return "OK:Download/" + IMAGE_SUB_FOLDER + "/" + filename;
                } else {
                    File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), IMAGE_SUB_FOLDER);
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
