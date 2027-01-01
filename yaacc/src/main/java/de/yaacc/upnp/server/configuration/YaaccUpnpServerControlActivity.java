/*
 * Copyright (C) 2025 Tobias Schoene www.yaacc.de
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation; either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA  02111-1307, USA.
 */
package de.yaacc.upnp.server.configuration;

import android.annotation.SuppressLint;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.CheckBox;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.res.ResourcesCompat;
import androidx.documentfile.provider.DocumentFile;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.switchmaterial.SwitchMaterial;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

import de.yaacc.R;
import de.yaacc.Yaacc;
import de.yaacc.settings.SettingsActivity;
import de.yaacc.upnp.server.YaaccUpnpServerService;
import de.yaacc.upnp.server.contentdirectory.MediaPathFilter;
import de.yaacc.upnp.server.contentdirectory.SafDirectory;
import de.yaacc.upnp.server.contentdirectory.SafDirectoryLister;
import de.yaacc.util.AboutActivity;
import de.yaacc.util.InterfaceResolutionHelper;
import de.yaacc.util.MediaStoreScanner;
import de.yaacc.util.NotificationId;
import de.yaacc.util.SAFCacheManager;
import de.yaacc.util.SafPermissionManager;
import de.yaacc.util.ThemeHelper;
import de.yaacc.util.YaaccLogActivity;
import de.yaacc.util.YaaccLogger;

/**
 * Control activity for the yaacc upnp server.
 * <p>
 * The shared folders tree reads folders on ONE background thread owned by the activity (file system
 * and document provider calls are never made on the main thread); the main thread only builds rows
 * from the plain {@link TreeNodeData} the worker produced and inserts a folder's children as one range.
 */
public class YaaccUpnpServerControlActivity extends AppCompatActivity {

    private static final int REQUEST_CODE_OPEN_DOCUMENT_TREE = 1001;
    private TreeViewAdapter treeViewAdapter;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "yaacc-shared-folders");
        thread.setDaemon(true);
        return thread;
    });
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    // main thread only: set in onDestroy; counts the tree builds so a result of a replaced tree is dropped
    private boolean destroyed;
    private int treeGeneration;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_yaacc_upnp_server_control);
        SharedPreferences preferences = PreferenceManager
                .getDefaultSharedPreferences(getApplicationContext());
        boolean receiverActive = preferences.getBoolean(getString(R.string.settings_local_server_receiver_chkbx), false);
        CheckBox receiverCheckBox = findViewById(R.id.receiverEnabled);
        receiverCheckBox.setChecked(receiverActive);
        receiverCheckBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            SharedPreferences.Editor editor = preferences.edit();
            editor.putBoolean(getApplicationContext().getString(R.string.settings_local_server_receiver_chkbx), isChecked);
            editor.apply();
        });
        boolean providerActive = preferences.getBoolean(getString(R.string.settings_local_server_provider_chkbx), false);
        CheckBox providerCheckBox = findViewById(R.id.providerEnabled);
        providerCheckBox.setChecked(providerActive);
        providerCheckBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            SharedPreferences.Editor editor = preferences.edit();
            editor.putBoolean(getApplicationContext().getString(R.string.settings_local_server_provider_chkbx), isChecked);
            editor.apply();
        });
        boolean proxyActive = preferences.getBoolean(getString(R.string.settings_local_server_proxy_chkbx), false);
        CheckBox proxyCheckBox = findViewById(R.id.proxyEnabled);
        proxyCheckBox.setChecked(proxyActive);
        proxyCheckBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            SharedPreferences.Editor editor = preferences.edit();
            editor.putBoolean(getApplicationContext().getString(R.string.settings_local_server_proxy_chkbx), isChecked);
            editor.apply();
        });

        boolean filterActive = preferences.getBoolean(getString(R.string.settings_local_server_media_filter_chkbx), true);
        CheckBox mediaFilterCheckBox = findViewById(R.id.filterEnabled);
        mediaFilterCheckBox.setChecked(filterActive);
        mediaFilterCheckBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            SharedPreferences.Editor editor = preferences.edit();
            editor.putBoolean(getApplicationContext().getString(R.string.settings_local_server_media_filter_chkbx), isChecked);
            editor.apply();
        });


        SwitchMaterial localServerEnabledSwitch = findViewById(R.id.serverOnOff);
        localServerEnabledSwitch.setChecked(preferences.getBoolean(getApplicationContext().getString(R.string.settings_local_server_chkbx), false));
        localServerEnabledSwitch.requestFocus(); // issue 350: the keys of a remote control start on the first control (without it nothing has the focus); no effect in the touch mode
        localServerEnabledSwitch.setOnClickListener((v -> {
            SharedPreferences.Editor editor = preferences.edit();
            editor.putBoolean(v.getContext().getString(R.string.settings_local_server_chkbx), localServerEnabledSwitch.isChecked());
            editor.apply();
            if (localServerEnabledSwitch.isChecked()) {
                start();
            } else {
                stop();
            }
        }));
        ImageButton resetButton = findViewById(R.id.sharedFoldersReset);
        Drawable icon = ThemeHelper.tintDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.outline_database_off_32, getTheme()), getTheme());
        resetButton.setImageDrawable(icon);
        resetButton.setOnClickListener(v -> {
                    MediaPathFilter.resetMediaPaths(getApplicationContext());
                    MediaPathFilter.resetSelectedSafPathes(getApplicationContext());
                    buildFileSystemTree();
                }
        );

        ImageButton safButton = findViewById(R.id.sharedFoldersAddSaf);
        icon = ThemeHelper.tintDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.ic_search_bookmark, getTheme()), getTheme());
        safButton.setImageDrawable(icon);
        safButton.setOnClickListener(v -> selectSafContent());

        ImageButton clearCacheButton = findViewById(R.id.clearSafCache);
        icon = ThemeHelper.tintDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.ic_baseline_refresh_32, getTheme()), getTheme());
        clearCacheButton.setImageDrawable(icon);
        clearCacheButton.setOnClickListener(v -> {
            SAFCacheManager.getInstance(getApplicationContext()).clearCache();
            SAFCacheManager.getInstance(getApplicationContext()).preloadSafDurations();
            Toast.makeText(getApplicationContext(), "SAF cache cleared and reindexing started", Toast.LENGTH_SHORT).show();
        });

        ImageButton mediaStoreRescanButton = findViewById(R.id.mediaStoreRescan);
        icon = ThemeHelper.tintDrawable(ResourcesCompat.getDrawable(getResources(), R.drawable.ic_baseline_refresh_32, getTheme()), getTheme());
        mediaStoreRescanButton.setImageDrawable(icon);
        mediaStoreRescanButton.setOnClickListener(v -> {
            new Timer().schedule(new TimerTask() {
                @Override
                public void run() {
                    new MediaStoreScanner().scanMediaFiles(YaaccUpnpServerControlActivity.this);
                }
            }, 10L);
        });

        TextView localServerControlInterface = findViewById(R.id.localServerControlInterface);
        String[] ipConfig = InterfaceResolutionHelper.getIfAndIpAddress(this);
        localServerControlInterface.setText(ipConfig[1] + "@" + ipConfig[0]);


        RecyclerView recyclerView = findViewById(R.id.folders_recycler_view);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        recyclerView.setNestedScrollingEnabled(false);
        TypedValue typedValue = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.colorBackground, typedValue, true);
        recyclerView.setBackgroundColor(typedValue.data);

        TreeViewHolderFactory factory = (v, layout) -> new TreeViewHolder(v);
        treeViewAdapter = new TreeViewAdapter(factory);
        recyclerView.setAdapter(treeViewAdapter);
        treeViewAdapter.setTreeNodeClickListener((treeNode, nodeView) -> onTreeNodeClicked(treeNode));
        buildFileSystemTree();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        mainHandler.removeCallbacksAndMessages(null);
        // A listing that is already running finishes into the listing cache (a recreated screen reuses it).
        worker.shutdownNow();
        super.onDestroy();
    }

    private void selectSafContent() {
        if (!SafPermissionManager.canAddMorePermissions(this)) {
            YaaccLogger.w(getClass().getName(), "Cannot add more SAF permissions. Limit reached: " +
                    SafPermissionManager.getPermissionCount(this));
            // TODO: Show user dialog about limit
            return;
        }

        YaaccLogger.w(getClass().getName(), "Starting SAF picker.");
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQUEST_CODE_OPEN_DOCUMENT_TREE);
    }

    /**
     * Builds the root nodes (the external storage's top level and the saved SAF trees) on the worker
     * and shows them when they are ready. A newer build makes an older result obsolete.
     */
    private void buildFileSystemTree() {
        final int generation = ++treeGeneration;
        final Context appContext = getApplicationContext();
        runInBackground(() -> {
            List<TreeNode> fileRoots = readRoots(appContext);
            runOnMainThread(() -> {
                if (generation == treeGeneration) {
                    treeViewAdapter.updateTreeNodes(fileRoots);
                }
            });
        });
    }

    // worker thread
    private List<TreeNode> readRoots(Context appContext) {
        long start = SystemClock.elapsedRealtime();
        List<TreeNode> fileRoots = new ArrayList<>();
        File externalStorageRoot = Environment.getExternalStorageDirectory(); // Or any other root path
        // Check if external storage is readable
        if (Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState()) ||
                Environment.MEDIA_MOUNTED_READ_ONLY.equals(Environment.getExternalStorageState())) {

            if (externalStorageRoot.exists() && externalStorageRoot.isDirectory()) {
                // Add top-level directories from the chosen root
                File[] topLevelFiles = externalStorageRoot.listFiles();
                if (topLevelFiles != null) {
                    fileRoots.addAll(TreeNodeFactory.fileChildren(topLevelFiles, R.layout.file_list_item));
                } else {
                    YaaccLogger.e(getClass().getName(), "Could not list files in root: " + externalStorageRoot.getAbsolutePath());
                }
            } else {
                YaaccLogger.e(getClass().getName(), "Root directory does not exist or is not a directory: " + externalStorageRoot.getAbsolutePath());
            }
        } else {
            YaaccLogger.e(getClass().getName(), "External storage not readable.");
        }

        if (fileRoots.isEmpty()) {
            YaaccLogger.w(getClass().getName(), "No file system roots found or storage unavailable. Adding a placeholder.");
        }

        Set<String> safUris = MediaPathFilter.getSafPathes(appContext);
        if (safUris != null) {
            for (String uriString : safUris) {
                try {
                    DocumentFile docRoot = DocumentFile.fromTreeUri(appContext, Uri.parse(uriString));
                    if (docRoot != null && docRoot.exists()) {
                        fileRoots.add(TreeNodeFactory.safRoot(docRoot.getUri().toString(), docRoot.getName(),
                                docRoot.isDirectory(), R.layout.file_list_item));
                    } else {
                        YaaccLogger.w(getClass().getName(), "SAF root not accessible: " + uriString);
                    }
                } catch (Exception e) {
                    YaaccLogger.e(getClass().getName(), "Error restoring SAF uri: " + uriString, e);
                }
            }
        }
        YaaccLogger.d(getClass().getName(), "Shared folders roots=" + fileRoots.size() + " read in "
                + (SystemClock.elapsedRealtime() - start) + " ms");
        return fileRoots;
    }

    /**
     * A click on a row (the adapter toggles selection and expands or collapses a folder whose children
     * are known): reads the children of a folder that was not read yet; a second click while they are
     * read gives that up (collapse).
     */
    private void onTreeNodeClicked(TreeNode treeNode) {
        TreeNodeData data = treeNode.getValue();
        // per row, so verbose only
        YaaccLogger.v(getClass().getName(), "Click on TreeNode with value " + data);
        if (!data.isDirectory()) {
            return;
        }
        if (treeNode.isLoading()) {
            treeNode.cancelLoading();
            treeViewAdapter.notifyNodeChanged(treeNode);
        } else if (!treeNode.isLoaded()) {
            loadChildren(treeNode);
        }
    }

    private void loadChildren(TreeNode treeNode) {
        final int loadGeneration = treeNode.startLoading();
        final int generation = treeGeneration;
        final TreeNodeData data = treeNode.getValue();
        final int layoutId = treeNode.getLayoutId();
        final Context appContext = getApplicationContext();
        treeViewAdapter.notifyNodeChanged(treeNode);
        runInBackground(() -> {
            List<TreeNode> children = null;
            try {
                children = readChildren(appContext, data, layoutId);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                YaaccLogger.d(getClass().getName(), "Listing of " + data + " interrupted");
                return;
            } catch (Exception e) {
                YaaccLogger.w(getClass().getName(), "Listing of " + data + " failed: " + e);
            }
            final List<TreeNode> loaded = children;
            runOnMainThread(() -> onChildrenLoaded(treeNode, loadGeneration, generation, loaded));
        });
    }

    // worker thread; null if the folder cannot be read (the next click asks again)
    private List<TreeNode> readChildren(Context appContext, TreeNodeData data, int layoutId) throws Exception {
        long start = SystemClock.elapsedRealtime();
        List<TreeNode> children;
        if (data.isSaf()) {
            // ONE provider query for the names, types and ids of all children (shared with the server's cache)
            SafDirectory directory = SafDirectoryLister.list(appContext, data.getPath()).value;
            if (directory.entries.isEmpty() && !directory.isCacheable()) {
                return null;
            }
            Uri folderUri = Uri.parse(directory.rootUri != null ? directory.rootUri : data.getPath());
            children = TreeNodeFactory.safChildren(directory.entries,
                    entry -> SafDirectoryLister.childDocumentUri(folderUri, entry.documentId).toString(), layoutId);
            YaaccLogger.d(getClass().getName(), "SAF tree " + data.getPath() + " children=" + children.size()
                    + " loaded in " + (SystemClock.elapsedRealtime() - start) + " ms");
        } else {
            File[] files = new File(data.getPath()).listFiles();
            if (files == null) {
                return null;
            }
            children = TreeNodeFactory.fileChildren(files, layoutId);
            YaaccLogger.d(getClass().getName(), "Folder " + data.getPath() + " children=" + children.size()
                    + " loaded in " + (SystemClock.elapsedRealtime() - start) + " ms");
        }
        return children;
    }

    // main thread
    private void onChildrenLoaded(TreeNode treeNode, int loadGeneration, int generation, List<TreeNode> children) {
        if (generation != treeGeneration) {
            return; // the tree was rebuilt meanwhile
        }
        if (children == null) {
            if (treeNode.failLoading(loadGeneration)) {
                treeViewAdapter.notifyNodeChanged(treeNode);
            }
            return;
        }
        if (!treeNode.finishLoading(loadGeneration, children)) {
            YaaccLogger.v(getClass().getName(), "Ignoring the stale children of " + treeNode.getValue());
            return;
        }
        if (children.isEmpty()) {
            treeViewAdapter.notifyNodeChanged(treeNode); // the expand symbol goes away
        } else {
            treeViewAdapter.expandNode(treeNode); // all children as one inserted range
        }
    }

    private void runInBackground(Runnable task) {
        if (destroyed) {
            return;
        }
        try {
            worker.execute(task);
        } catch (RejectedExecutionException e) {
            YaaccLogger.d(getClass().getName(), "Screen is closing, work dropped");
        }
    }

    private void runOnMainThread(Runnable task) {
        mainHandler.post(() -> {
            if (!destroyed) {
                task.run();
            }
        });
    }


    private void start() {

        YaaccUpnpServerControlActivity.this.startForegroundService(new Intent(getApplicationContext(),
                YaaccUpnpServerService.class));


        SharedPreferences preferences = PreferenceManager
                .getDefaultSharedPreferences(getApplicationContext());
        SharedPreferences.Editor editor = preferences.edit();
        editor.putBoolean(getString(R.string.settings_local_server_chkbx), true);
        editor.apply();
    }

    private void stop() {
        YaaccUpnpServerControlActivity.this.stopService(new Intent(getApplicationContext(),
                YaaccUpnpServerService.class));
        SharedPreferences preferences = PreferenceManager
                .getDefaultSharedPreferences(getApplicationContext());
        SharedPreferences.Editor editor = preferences.edit();
        editor.putBoolean(getString(R.string.settings_local_server_chkbx), false);
        editor.apply();
    }

    @Override
    // Lint cannot infer that the masked takeFlags is a valid READ-only grant flag.
    @SuppressLint("WrongConstant")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_CODE_OPEN_DOCUMENT_TREE && resultCode == RESULT_OK) {
            if (data != null) {
                Uri treeUri = data.getData();
                if (treeUri != null) {
                    try {
                        final int takeFlags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        getContentResolver().takePersistableUriPermission(treeUri, takeFlags);
                    } catch (Exception e) {
                        YaaccLogger.w(getClass().getName(), "Could not take persistable uri permission", e);
                    }

                    Set<String> uriSet = MediaPathFilter.getSafPathes(getApplicationContext());
                    if (uriSet == null) {
                        uriSet = new HashSet<>();
                    } else {
                        uriSet = new HashSet<>(uriSet);
                    }
                    DocumentFile doc = DocumentFile.fromTreeUri(this, treeUri);
                    if (doc != null) {
                        String newUri = doc.getUri().toString();
                        // Remove any existing parent URIs that are now redundant
                        uriSet.removeIf(existingUri -> newUri.startsWith(existingUri));
                        // Remove any existing child URIs that are now redundant
                        uriSet.removeIf(existingUri -> existingUri.startsWith(newUri));
                        uriSet.add(newUri);
                    }
                    MediaPathFilter.saveSafPathes(getApplicationContext(), uriSet);

                    // Also add to selected paths for content directory
                    Set<String> selectedUriSet = MediaPathFilter.getSelectedSafPathes(getApplicationContext());
                    if (selectedUriSet == null) {
                        selectedUriSet = new HashSet<>();
                    } else {
                        selectedUriSet = new HashSet<>(selectedUriSet);
                    }
                    String newUri = doc.getUri().toString();
                    selectedUriSet.removeIf(existingUri -> newUri.startsWith(existingUri));
                    selectedUriSet.removeIf(existingUri -> existingUri.startsWith(newUri));
                    selectedUriSet.add(newUri);
                    MediaPathFilter.saveSelectedSafPathes(getApplicationContext(), selectedUriSet);

                    // rebuild tree with newly added SAF root
                    buildFileSystemTree();
                }
            }
        }
    }


    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        // Inflate the menu; this adds items to the action bar if it is present.
        getMenuInflater().inflate(R.menu.activity_yaacc_upnp_server_control,
                menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.menu_exit) {
            exit();
            return true;
        } else if (item.getItemId() == R.id.menu_settings) {
            Intent i = new Intent(this, SettingsActivity.class);
            startActivity(i);
            return true;
        } else if (item.getItemId() == R.id.yaacc_log) {
            YaaccLogActivity.showLog(this);
            return true;
        } else if (item.getItemId() == R.id.yaacc_about) {
            AboutActivity.showAbout(this);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void exit() {
        stop();
        NotificationManager mNotificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        mNotificationManager.cancel(NotificationId.UPNP_SERVER.getId());
        ((Yaacc) getApplicationContext()).exit();
    }
}
