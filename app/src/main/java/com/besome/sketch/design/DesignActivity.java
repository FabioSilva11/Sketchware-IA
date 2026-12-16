package com.besome.sketch.design;

import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.DialogInterface;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.Pair;
import android.util.Base64;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.Toolbar;
import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.view.GravityCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentPagerAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager.widget.ViewPager;

import com.besome.sketch.adapters.JavaFileAdapter;
import com.besome.sketch.beans.ProjectFileBean;
import com.besome.sketch.beans.ProjectResourceBean;
import com.besome.sketch.beans.ViewBean;
import com.besome.sketch.common.SrcViewerActivity;
import com.besome.sketch.editor.manage.ManageCollectionActivity;
import com.besome.sketch.editor.manage.ViewSelectorActivity;
import com.besome.sketch.editor.manage.font.ManageFontActivity;
import com.besome.sketch.editor.manage.image.ManageImageActivity;
import com.besome.sketch.editor.manage.lottie.ManageLottieActivity;
import com.besome.sketch.editor.manage.library.ManageLibraryActivity;
import com.besome.sketch.editor.manage.sound.ManageSoundActivity;
import com.besome.sketch.editor.manage.view.ManageViewActivity;
import com.besome.sketch.editor.view.ViewEditor;
import com.besome.sketch.lib.base.BaseAppCompatActivity;
import com.besome.sketch.lib.ui.CustomViewPager;
import com.besome.sketch.tools.CompileLogActivity;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.crashlytics.FirebaseCrashlytics;
import com.topjohnwu.superuser.Shell;

import de.hdodenhof.circleimageview.CircleImageView;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import pro.sketchware.core.PreferenceStore;
import pro.sketchware.core.DeviceEnvironmentUtils;
import pro.sketchware.compiler.LayoutXmlGenerator;
import pro.sketchware.compiler.ProjectBuilder;
import pro.sketchware.editor.ViewEditorFragment;
import pro.sketchware.editor.ToastFactory;
import pro.sketchware.editor.BlockHistoryManager;
import pro.sketchware.editor.LogicComponentListFragment;
import pro.sketchware.editor.ViewHistoryManager;
import pro.sketchware.beans.ProjectDataManager;
import pro.sketchware.workspace.ProjectFileManager;
import pro.sketchware.workspace.ProjectDataManagerRegistry;
import pro.sketchware.filemanagers.ProjectResourceManager;
import pro.sketchware.workspace.RecentProjectsRegistry;
import pro.sketchware.editor.EditorViewUtils;
import pro.sketchware.editor.LogicEventEditorFragment;
import pro.sketchware.workspace.WorkspacePathManager;
import pro.sketchware.core.MapValueUtils;
import pro.sketchware.workspace.ProjectWorkspaceManager;
import pro.sketchware.filemanagers.ProjectResourceStore;
import dev.chrisbanes.insetter.Insetter;
import mod.agus.jcoderz.editor.manage.permission.ManagePermissionActivity;
import mod.agus.jcoderz.editor.manage.resource.ManageResourceActivity;
import mod.hey.studios.activity.managers.assets.ManageAssetsActivity;
import mod.hey.studios.activity.managers.java.ManageJavaActivity;
import mod.hey.studios.compiler.kotlin.KotlinCompilerBridge;
import mod.hey.studios.project.custom_blocks.CustomBlocksDialog;
import mod.hey.studios.project.proguard.ManageProguardActivity;
import mod.hey.studios.project.proguard.ProguardHandler;
import mod.hey.studios.project.stringfog.ManageStringFogFragment;
import mod.hey.studios.project.stringfog.StringfogHandler;
import mod.hey.studios.util.Helper;
import mod.hey.studios.util.ProjectMapUtils;
import mod.hey.studios.util.SystemLogPrinter;
import mod.hilal.saif.activities.android_manifest.AndroidManifestInjection;
import mod.hilal.saif.activities.tools.ConfigActivity;
import mod.jbk.build.BuildProgressReceiver;
import mod.jbk.build.BuiltInLibraries;
import mod.jbk.diagnostic.CompileErrorSaver;
import mod.jbk.diagnostic.MissingFileException;
import mod.jbk.util.LogUtil;
import mod.khaled.logcat.LogReaderActivity;
import pro.sketchware.R;
import pro.sketchware.utility.AdManager;
import pro.sketchware.activities.appcompat.ManageAppCompatActivity;
import pro.sketchware.activities.editor.command.ManageXMLCommandActivity;
import pro.sketchware.activities.editor.view.CodeViewerActivity;
import pro.sketchware.activities.editor.view.ViewCodeEditorActivity;
import pro.sketchware.activities.resourceseditor.ResourcesEditorActivity;
import pro.sketchware.dialogs.BuildSettingsBottomSheet;
import pro.sketchware.utility.FileUtil;
import pro.sketchware.utility.ProjectStrings;
import pro.sketchware.utility.SketchwareUtil;
import pro.sketchware.utility.ThemeUtils;
import pro.sketchware.utility.apk.ApkSignatures;
import com.besome.sketch.beans.HistoryViewBean;
import pro.sketchware.managers.inject.InjectRootLayoutManager;
import com.besome.sketch.editor.manage.library.material3.Material3LibraryManager;
import pro.sketchware.tools.ViewBeanParser;
import pro.sketchware.utility.TranslationFunction;

public class DesignActivity extends BaseAppCompatActivity implements View.OnClickListener {
    public static String sc_id;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final FirebaseCrashlytics crashlytics = FirebaseCrashlytics.getInstance();
    private ImageView xmlLayoutOrientation;
    private static final String STATE_WAITING_FOR_RECOVERY = "waiting_for_project_recovery";
    private boolean B;
    private int currentTabNumber;
    private CustomViewPager viewPager;
    private CoordinatorLayout coordinatorLayout;
    private DrawerLayout drawer;
    private ProjectWorkspaceManager q;
    private PreferenceStore r;
    private PreferenceStore t;
    private Menu bottomMenu;
    private PopupMenu bottomPopupMenu;
    private MaterialButton btnRun;
    private MaterialButton btnOptions;
    private MaterialButton btnCanvasTools;
    private ProjectFileBean projectFile;
    private TextView fileName;
    private String currentJavaFileName;
    private AlertDialog aiLayoutLoadingDialog;
    private TextView aiLayoutLoadingTitle;
    private TextView aiLayoutLoadingSubtitle;
    private TextView aiLayoutReferenceImageLabel;
    private LinearLayout aiLayoutReferenceImagePreviewList;
    private final ArrayList<Uri> aiLayoutReferenceImageUris = new ArrayList<>();
    private ViewEditorFragment viewTabAdapter;
    private StringsTabFragment stringsTabAdapter;
    private final ActivityResultLauncher<Intent> openCollectionManager = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
        if (result.getResultCode() == RESULT_OK) {
            if (viewTabAdapter != null) {
                viewTabAdapter.j();
            }
        }
    });
    private final ActivityResultLauncher<Intent> openResourcesManager = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
        if (result.getResultCode() == RESULT_OK) {
            if (viewTabAdapter != null && viewPager.getCurrentItem() == 0) {
                viewTabAdapter.i();
                refreshViewTabAdapter();
            }
        }
    });
    private final ActivityResultLauncher<Intent> openViewCodeEditor = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
        if (result.getResultCode() == RESULT_OK) {
            if (viewTabAdapter != null) {
                viewTabAdapter.i();
            }
        }
    });
    private LogicEventEditorFragment eventTabAdapter;
    private LogicComponentListFragment componentTabAdapter;
    private final ActivityResultLauncher<Intent> openImageManager = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
        if (result.getResultCode() == RESULT_OK) {
            refresh();
        }
    });
    public final ActivityResultLauncher<Intent> changeOpenFile = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
        if (result.getResultCode() == Activity.RESULT_OK) {
            assert result.getData() != null;
            projectFile = result.getData().getParcelableExtra("project_file");
            refresh();
        }
    });
    private final ActivityResultLauncher<Intent> openLibraryManager = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
        if (result.getResultCode() == RESULT_OK) {
            refresh();
            if (viewTabAdapter != null) {
                viewTabAdapter.n();
            }
        }
    });
    private final ActivityResultLauncher<Intent> openViewManager = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
        if (result.getResultCode() == RESULT_OK) {
            refresh();
        }
    });
    private final ActivityResultLauncher<String> selectAiLayoutReferenceImages = registerForActivityResult(new ActivityResultContracts.GetMultipleContents(), uris -> {
        if (uris != null && !uris.isEmpty()) {
            aiLayoutReferenceImageUris.clear();
            aiLayoutReferenceImageUris.addAll(uris);
            updateAiLayoutReferenceImagePreview();
        }
    });
    private BuildTask currentBuildTask;
    private final BroadcastReceiver buildCancelReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (BuildTask.ACTION_CANCEL_BUILD.equals(intent.getAction())) {
                if (currentBuildTask != null) {
                    currentBuildTask.cancelBuild();
                }
            }
        }
    };

    /**
     * Saves the app's version information to the currently opened Sketchware project file.
     */
    private void saveVersionCodeInformationToProject() {
        HashMap<String, Object> projectMetadata = RecentProjectsRegistry.b(sc_id);
        if (projectMetadata != null) {
            projectMetadata.put("sketchware_ver", DeviceEnvironmentUtils.d(getApplicationContext()));
            RecentProjectsRegistry.b(sc_id, projectMetadata);
        }
    }

    private void loadProject(boolean haveSavedState) {
        ProjectResourceManager var2;
        synchronized (ProjectDataManagerRegistry.class) {
            // Default getters can populate the process-wide cache using snapshots.
            // Rebuild from saved data before showing recovery, even on rotation.
            if (!haveSavedState) {
                ProjectDataManagerRegistry.a();
            }
            ProjectDataManagerRegistry.a(sc_id, haveSavedState);
            ProjectFileManager fileManager = ProjectDataManagerRegistry.b(sc_id, haveSavedState);
            projectFile = fileManager.b(ProjectFileBean.DEFAULT_XML_NAME);
            var2 = ProjectDataManagerRegistry.d(sc_id, haveSavedState);
            ProjectDataManagerRegistry.c(sc_id, haveSavedState);
        }
        ViewHistoryManager.c(sc_id);
        BlockHistoryManager.d(sc_id);
        if (!haveSavedState) {
            var2.f();
            var2.g();
            var2.e();
        }
    }

    private ProjectFileBean getDefaultProjectFile() {
        return ProjectDataManagerRegistry.b(sc_id).b(ProjectFileBean.DEFAULT_XML_NAME);
    }

    private void refreshFileSelector() {
        if (projectFile == null) {
            projectFile = getDefaultProjectFile();
        }

        String javaFileName = projectFile.getJavaName();
        String xmlFileName = projectFile.getXmlName();

        if (!javaFileName.isEmpty()) {
            currentJavaFileName = javaFileName;
        }

        if (viewPager.getCurrentItem() == 0) {
            if (!ProjectFileBean.DEFAULT_XML_NAME.equals(xmlFileName) && ProjectDataManagerRegistry.b(sc_id).b(xmlFileName) == null) {
                projectFile = getDefaultProjectFile();
                xmlFileName = ProjectFileBean.DEFAULT_XML_NAME;
            }
            fileName.setText(xmlFileName);
        } else if (viewPager.getCurrentItem() == 1 || viewPager.getCurrentItem() == 2) {
            if (!ProjectFileBean.DEFAULT_JAVA_NAME.equals(currentJavaFileName) && ProjectDataManagerRegistry.b(sc_id).a(currentJavaFileName) == null) {
                projectFile = getDefaultProjectFile();
                currentJavaFileName = ProjectFileBean.DEFAULT_JAVA_NAME;
            }
            fileName.setText(currentJavaFileName);
        } else if (viewPager.getCurrentItem() == 3) {
            fileName.setText("strings.xml");
        }
    }

    private void refreshViewTabAdapter() {
        if (viewTabAdapter != null && projectFile != null) {
            int orientation = projectFile.orientation;
            if (orientation == ProjectFileBean.ORIENTATION_PORTRAIT) {
                xmlLayoutOrientation.setImageResource(R.drawable.ic_screen_portrait_grey600_24dp);
            } else if (orientation == ProjectFileBean.ORIENTATION_LANDSCAPE) {
                xmlLayoutOrientation.setImageResource(R.drawable.ic_screen_landscape_grey600_24dp);
            } else {
                xmlLayoutOrientation.setImageResource(R.drawable.ic_screen_rotation_grey600_24dp);
            }
            viewTabAdapter.initialize(projectFile);
        }
    }

    private void refreshEventTabAdapter() {
        if (eventTabAdapter != null && projectFile != null) {
            eventTabAdapter.setCurrentActivity(projectFile);
            eventTabAdapter.refreshEvents();
        }
    }

    private void refreshComponentTabAdapter() {
        if (componentTabAdapter != null && projectFile != null) {
            componentTabAdapter.setProjectFile(projectFile);
            componentTabAdapter.refreshData();
        }
    }

    private void refresh() {
        refreshFileSelector();
        int tab = viewPager.getCurrentItem();
        if (tab == 0) {
            refreshViewTabAdapter();
        } else if (tab == 1) {
            refreshEventTabAdapter();
        } else if (tab == 2) {
            refreshComponentTabAdapter();
        } else if (tab == 3) {
            refreshStringsTabAdapter();
        }
    }

    private void refreshStringsTabAdapter() {
        if (stringsTabAdapter != null) {
            stringsTabAdapter.refreshList();
        }
    }

    public void setTouchEventEnabled(boolean touchEventEnabled) {
        if (touchEventEnabled) {
            viewPager.enableTouchEvent();
        } else {
            viewPager.disableTouchEvent();
        }
    }

    /**
     * Shows a Snackbar indicating that a problem occurred while compiling. The user can click on "SHOW" to get to {@link CompileLogActivity}.
     *
     * @param error The error, to be later displayed as text in {@link CompileLogActivity}
     */
    private void indicateCompileErrorOccurred(String error) {
        new CompileErrorSaver(sc_id).writeLogsToFile(error);
        Snackbar snackbar = Snackbar.make(coordinatorLayout, "Show compile log", Snackbar.LENGTH_INDEFINITE);
        snackbar.setAction(Helper.getResString(R.string.common_word_show), v -> {
            if (!EditorViewUtils.a()) {
                snackbar.dismiss();
                Intent intent = new Intent(getApplicationContext(), CompileLogActivity.class);
                intent.putExtra("sc_id", sc_id);
                intent.putExtra("showingLastError", true);
                intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(intent);
            }
        });
        snackbar.show();
    }

    @Override
    public void finish() {
        ProjectDataManagerRegistry.a();
        ViewHistoryManager.a();
        BlockHistoryManager.a();
        setResult(RESULT_CANCELED, getIntent());
        super.finish();
    }

    private void checkForUnsavedProjectData() {
        if (ProjectDataManagerRegistry.c(sc_id).g() || ProjectDataManagerRegistry.b(sc_id).g() || ProjectDataManagerRegistry.d(sc_id).q() || ProjectDataManagerRegistry.a(sc_id).d() || ProjectDataManagerRegistry.a(sc_id).c()) {
            askIfToRestoreOldUnsavedProjectData();
        }
    }

    /**
     * Opens the debug APK to install.
     */
    private void installBuiltApk() {
        if (!ConfigActivity.isSettingEnabled(ConfigActivity.SETTING_ROOT_AUTO_INSTALL_PROJECTS)) {
            requestPackageInstallerInstall();
        } else {
            File apkUri = new File(q.finalToInstallApkPath);
            long length = apkUri.length();
            Shell.getShell(shell -> {
                if (shell.isRoot()) {
                    List<String> stdout = new LinkedList<>();
                    List<String> stderr = new LinkedList<>();

                    Shell.cmd("cat " + apkUri + " | pm install -S " + length).to(stdout, stderr).submit(result -> {
                        if (result.isSuccess()) {
                            SketchwareUtil.toast("Package installed successfully!");
                            if (ConfigActivity.isSettingEnabled(ConfigActivity.SETTING_ROOT_AUTO_OPEN_AFTER_INSTALLING)) {
                                Intent launcher = getPackageManager().getLaunchIntentForPackage(q.packageName);
                                if (launcher != null) {
                                    startActivity(launcher);
                                } else {
                                    SketchwareUtil.toastError("Couldn't launch project, either not installed or not with launcher activity.");
                                }
                            }
                        } else {
                            String sharedErrorMessage = "Failed to install package, result code: " + result.getCode() + ". ";
                            SketchwareUtil.toastError(sharedErrorMessage + "Logs are available in /Internal storage/.sketchware/debug.txt", Toast.LENGTH_LONG);
                            LogUtil.e("DesignActivity", sharedErrorMessage + "stdout: " + stdout + ", stderr: " + stderr);
                        }
                    });
                } else {
                    SketchwareUtil.toastError("No root access granted. Continuing using default package install prompt.");
                    requestPackageInstallerInstall();
                }
            });
        }
    }

    private void requestPackageInstallerInstall() {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        Uri apkUri = FileProvider.getUriForFile(getApplicationContext(), getApplicationContext().getPackageName() + ".provider", new File(q.finalToInstallApkPath));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        intent.setDataAndType(apkUri, "application/vnd.android.package-archive");

        startActivity(intent);
    }

    @Override
    public void onBackPressed() {
        if (drawer.isDrawerOpen(GravityCompat.END)) {
            drawer.closeDrawer(GravityCompat.END);
        } else if (viewTabAdapter.isPropertyViewVisible()) {
            hideViewPropertyView();
        } else {
            if (currentTabNumber > 0) {
                currentTabNumber--;
                viewPager.setCurrentItem(currentTabNumber);
            } else if (t.c("P12I2")) {
                k();
                saveChangesAndCloseProject();
            } else {
                showSaveBeforeQuittingDialog();
            }
        }
    }

    public void hideViewPropertyView() {
        viewTabAdapter.a(false);
    }

    private void saveChangesAndCloseProject() {
        k();
        SaveChangesProjectCloser saveChangesProjectCloser = new SaveChangesProjectCloser(this);
        saveChangesProjectCloser.execute();
    }

    private void saveProject() {
        k();
        ProjectSaver projectSaver = new ProjectSaver(this);
        projectSaver.execute();
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        enableEdgeToEdgeNoContrast();
        super.onCreate(savedInstanceState);
        setContentView(R.layout.design);
        if (!isStoragePermissionGranted()) {
            finish();
        }

        if (savedInstanceState == null) {
            sc_id = getIntent().getStringExtra("sc_id");
        } else {
            sc_id = savedInstanceState.getString("sc_id");
        }

        r = new PreferenceStore(getApplicationContext(), "P1");
        t = new PreferenceStore(getApplicationContext(), "P12");

        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setSubtitle(sc_id);
        setSupportActionBar(toolbar);
        toolbar.setNavigationOnClickListener(v -> onBackPressed());

        drawer = findViewById(R.id.drawer_layout);
        drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);

        Insetter.builder().margin(WindowInsetsCompat.Type.navigationBars()).applyToView(findViewById(R.id.container));

        coordinatorLayout = findViewById(R.id.layout_coordinator);
        fileName = findViewById(R.id.file_name);

        findViewById(R.id.file_name_container).setOnClickListener(this);

        btnRun = findViewById(R.id.btn_run);
        btnRun.setOnClickListener(v -> {
            if (currentBuildTask != null && !currentBuildTask.canceled && !currentBuildTask.isBuildFinished) {
                currentBuildTask.cancelBuild();
                return;
            }

            BuildTask buildTask = new BuildTask(this);
            currentBuildTask = buildTask;
            buildTask.execute();
        });

        btnOptions = findViewById(R.id.btn_options);
        btnOptions.setOnClickListener(v -> bottomPopupMenu.show());

        btnCanvasTools = findViewById(R.id.btn_canvas_tools);
        btnCanvasTools.setCheckable(true);
        btnCanvasTools.setOnClickListener(this::showCanvasTools);

        bottomPopupMenu = new PopupMenu(this, btnOptions);
        bottomMenu = bottomPopupMenu.getMenu();
        bottomMenu.add(Menu.NONE, 1, Menu.NONE, "Build Settings").setOnMenuItemClickListener(item -> {
            BuildSettingsBottomSheet sheet = BuildSettingsBottomSheet.newInstance(sc_id);
            sheet.show(getSupportFragmentManager(), BuildSettingsBottomSheet.TAG);
            return true;
        });
        bottomMenu.add(Menu.NONE, 2, Menu.NONE, "Clean temporary files").setVisible(false).setOnMenuItemClickListener(item -> {
            new Thread(() -> {
                FileUtil.deleteFile(q.projectMyscPath);
                updateBottomMenu();
                runOnUiThread(() -> SketchwareUtil.toast("Done cleaning temporary files!"));
            }).start();
            return true;
        });
        bottomMenu.add(Menu.NONE, 3, Menu.NONE, "Show last compile error").setOnMenuItemClickListener(item -> {
            new CompileErrorSaver(sc_id).showLastErrors(this);
            return true;
        });
        bottomMenu.add(Menu.NONE, 5, Menu.NONE, "Show source code").setOnMenuItemClickListener(item -> {
            showCurrentActivitySrcCode();
            return true;
        });
        bottomMenu.add(Menu.NONE, 4, Menu.NONE, "Install last built APK").setVisible(false).setOnMenuItemClickListener(item -> {
            if (FileUtil.isExistFile(q.finalToInstallApkPath)) {
                installBuiltApk();
            } else SketchwareUtil.toast("APK doesn't exist anymore");
            return true;
        });
        bottomMenu.add(Menu.NONE, 6, Menu.NONE, "Show Apk signatures").setVisible(false).setOnMenuItemClickListener(item -> {
            ApkSignatures apkSignatures = new ApkSignatures(this, q.finalToInstallApkPath);
            apkSignatures.showSignaturesDialog();
            return true;
        });
        bottomMenu.add(Menu.NONE, 7, Menu.NONE, "Direct XML editor").setOnMenuItemClickListener(item -> {
            toViewCodeEditor();
            return true;
        });
        bottomMenu.add(Menu.NONE, 8, Menu.NONE, "Reset Root Layout").setOnMenuItemClickListener(item -> {
            resetRootLayout();
            return true;
        });
        bottomPopupMenu.setOnDismissListener(menu -> btnOptions.setChecked(false));

        xmlLayoutOrientation = findViewById(R.id.img_orientation);
        viewPager = findViewById(R.id.viewpager);
        viewPager.setAdapter(new ViewPagerAdapter(getSupportFragmentManager()));
        viewPager.setOffscreenPageLimit(4);
        viewPager.addOnPageChangeListener(new ViewPager.OnPageChangeListener() {

            @Override
            public void onPageScrollStateChanged(int state) {
            }

            @Override
            public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {
            }

            @Override
            public void onPageSelected(int position) {
                if (currentTabNumber == 1) {
                    if (eventTabAdapter != null) {
                        eventTabAdapter.c();
                    }
                } else if (currentTabNumber == 2 && componentTabAdapter != null) {
                    componentTabAdapter.unselectAll();
                }
                btnCanvasTools.setVisibility(position == 0 ? View.VISIBLE : View.GONE);
                if (position == 0) {
                    bottomMenu.findItem(7).setVisible(true);
                    if (viewTabAdapter != null) {
                        viewTabAdapter.showHidePropertyView(true);
                        xmlLayoutOrientation.setImageResource(R.drawable.ic_mtrl_screen);
                    }
                } else if (position == 1) {
                    bottomMenu.findItem(7).setVisible(false);
                    if (viewTabAdapter != null) {
                        xmlLayoutOrientation.setImageResource(R.drawable.ic_mtrl_code);
                        viewTabAdapter.showHidePropertyView(false);
                        if (eventTabAdapter != null) {
                            eventTabAdapter.refreshEvents();
                        }
                    }
                } else if (position == 2) {
                    bottomMenu.findItem(7).setVisible(false);
                    if (viewTabAdapter != null) {
                        xmlLayoutOrientation.setImageResource(R.drawable.ic_mtrl_code);
                        viewTabAdapter.showHidePropertyView(false);
                        if (componentTabAdapter != null) {
                            componentTabAdapter.refreshData();
                        }
                    }
                } else if (position == 3) {
                    bottomMenu.findItem(7).setVisible(false);
                    if (viewTabAdapter != null) {
                        xmlLayoutOrientation.setImageResource(R.drawable.ic_mtrl_code);
                        viewTabAdapter.showHidePropertyView(false);
                    }
                    if (stringsTabAdapter != null) {
                        stringsTabAdapter.refreshList();
                    }
                }
                refresh();
                currentTabNumber = position;
                invalidateOptionsMenu();
            }
        });
        viewPager.getAdapter().notifyDataSetChanged();
        ((TabLayout) findViewById(R.id.tab_layout)).setupWithViewPager(viewPager);

        IntentFilter filter = new IntentFilter(BuildTask.ACTION_CANCEL_BUILD);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(buildCancelReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(buildCancelReceiver, filter);
        }

        AdManager.loadBanner(this, findViewById(R.id.ad_container));
    }

    private boolean isDebugApkExists() {
        if (q != null) {
            return FileUtil.isExistFile(q.finalToInstallApkPath);
        }
        return false;
    }

    private void updateBottomMenu() {
        if (bottomMenu != null) {
            handler.post(() -> {
                bottomMenu.findItem(2).setVisible(q != null && FileUtil.isExistFile(q.projectMyscPath));
                var isDebugApkExists = isDebugApkExists();
                bottomMenu.findItem(4).setVisible(isDebugApkExists);
                bottomMenu.findItem(6).setVisible(isDebugApkExists);
            });
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        unregisterReceiver(buildCancelReceiver);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.design_menu, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int itemId = item.getItemId();
        if (itemId == R.id.design_actionbar_titleopen_drawer) {
            if (!drawer.isDrawerOpen(GravityCompat.END)) {
                drawer.openDrawer(GravityCompat.END);
            }
        } else if (itemId == R.id.design_option_menu_title_save_project) {
            saveProject();
        } else if (itemId == R.id.design_option_menu_ai_generate_layout) {
            launchAiGenerateLayout();
        }

        return super.onOptionsItemSelected(item);
    }

    private void launchAiGenerateLayout() {
        try {
            View dialogView = getLayoutInflater().inflate(R.layout.dialog_ai_layout_generation, null);
            TextInputEditText promptInput = dialogView.findViewById(R.id.input_text);
            TextInputLayout promptContainer = dialogView.findViewById(R.id.input_layout_container);
            TextInputEditText referenceNotesInput = dialogView.findViewById(R.id.reference_image_notes);
            com.google.android.material.button.MaterialButtonToggleGroup modeGroup = dialogView.findViewById(R.id.mode_group);
            TextView modeHint = dialogView.findViewById(R.id.mode_hint);
            com.google.android.material.textfield.MaterialAutoCompleteTextView rootInput = dialogView.findViewById(R.id.root_container);
            com.google.android.material.chip.ChipGroup examples = dialogView.findViewById(R.id.example_chips);
            TextView capabilities = dialogView.findViewById(R.id.capabilities);
            aiLayoutReferenceImageLabel = dialogView.findViewById(R.id.reference_image_label);
            aiLayoutReferenceImagePreviewList = dialogView.findViewById(R.id.reference_image_preview_list);
            MaterialButton selectReferenceImageButton = dialogView.findViewById(R.id.button_select_reference_image);
            aiLayoutReferenceImageUris.clear();
            updateAiLayoutReferenceImagePreview();
            selectReferenceImageButton.setOnClickListener(v -> selectAiLayoutReferenceImages.launch("image/*"));

            String xmlName = projectFile != null ? projectFile.getXmlName() : "layout";
            boolean hasViews = projectFile != null && !ProjectDataManagerRegistry.a(sc_id).d(xmlName).isEmpty();
            modeGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
                if (!isChecked) return;
                modeHint.setText(getString(checkedId == R.id.mode_edit
                        ? R.string.ai_layout_generator_mode_edit_hint
                        : R.string.ai_layout_generator_mode_create_hint, xmlName));
            });
            modeGroup.check(hasViews ? R.id.mode_edit : R.id.mode_create);
            modeHint.setText(getString(hasViews ? R.string.ai_layout_generator_mode_edit_hint
                    : R.string.ai_layout_generator_mode_create_hint, xmlName));

            boolean appCompat = ProjectDataManagerRegistry.c(sc_id).c().isEnabled();
            boolean material3 = appCompat && new Material3LibraryManager(sc_id).isMaterial3Enabled();
            List<String> roots = new ArrayList<>();
            roots.add(getString(R.string.ai_layout_generator_root_auto));
            roots.add("LinearLayout");
            if (appCompat) roots.add("ConstraintLayout");
            roots.add("RelativeLayout");
            roots.add("FrameLayout");
            roots.add("ScrollView");
            rootInput.setSimpleItems(roots.toArray(new String[0]));
            rootInput.setText(roots.get(0), false);

            int[][] exampleTexts = {
                    {R.string.ai_layout_generator_example_login, R.string.ai_layout_generator_example_login_prompt},
                    {R.string.ai_layout_generator_example_profile, R.string.ai_layout_generator_example_profile_prompt},
                    {R.string.ai_layout_generator_example_settings, R.string.ai_layout_generator_example_settings_prompt},
                    {R.string.ai_layout_generator_example_card, R.string.ai_layout_generator_example_card_prompt},
                    {R.string.ai_layout_generator_example_form, R.string.ai_layout_generator_example_form_prompt}};
            for (int[] example : exampleTexts) {
                com.google.android.material.chip.Chip chip = new com.google.android.material.chip.Chip(this);
                chip.setText(example[0]);
                chip.setOnClickListener(v -> {
                    promptInput.setText(example[1]);
                    promptInput.setSelection(promptInput.length());
                });
                examples.addView(chip);
            }

            pro.sketchware.ia.layout.LayoutComponentRegistry registry = new pro.sketchware.ia.layout.LayoutComponentRegistry(appCompat, material3);
            List<String> componentNames = new ArrayList<>();
            for (pro.sketchware.ia.layout.LayoutComponentRegistry.Component component : registry.all()) {
                componentNames.add(component.name);
            }
            int images = ProjectDataManagerRegistry.d(sc_id).b == null ? 0 : ProjectDataManagerRegistry.d(sc_id).b.size();
            int layouts = ProjectDataManagerRegistry.b(sc_id).b().size() + ProjectDataManagerRegistry.b(sc_id).c().size() - 1;
            int colors = countColors();
            capabilities.setText(getString(R.string.ai_layout_generator_capabilities_body,
                    String.join(", ", componentNames), images, colors, Math.max(0, layouts)));

            var dialog = new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.ai_layout_generator_title)
                    .setIcon(R.drawable.ic_mtrl_auto_awesome)
                    .setView(dialogView)
                    .setPositiveButton(R.string.common_word_generate, null)
                    .setNegativeButton(R.string.common_word_cancel, null)
                    .create();

            dialog.setOnShowListener(unused -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String prompt = promptInput.getText() != null ? promptInput.getText().toString().trim() : "";
                if (prompt.isEmpty()) {
                    promptContainer.setError(getString(R.string.ai_layout_generator_empty_prompt));
                    promptInput.requestFocus();
                    return;
                }
                promptContainer.setError(null);
                boolean editing = modeGroup.getCheckedButtonId() == R.id.mode_edit;
                String root = rootInput.getText() == null ? "" : rootInput.getText().toString();
                if (root.equals(roots.get(0))) root = "";
                dialog.dismiss();
                showAiLayoutLoadingDialog(
                        R.string.ai_layout_generator_loading_title,
                        getString(R.string.ai_layout_generator_loading_subtitle)
                );
                String referenceNotes = referenceNotesInput.getText() != null
                        ? referenceNotesInput.getText().toString().trim()
                        : "";
                generateAndApplyLayoutAsync(prompt, editing, root, referenceNotes, new ArrayList<>(aiLayoutReferenceImageUris));
            }));

            dialog.show();
        } catch (Exception e) {
            e.printStackTrace();
            showAiLayoutErrorDialog(getString(
                    R.string.ai_layout_generator_error_generate,
                    getAiLayoutErrorDetail(e)
            ));
        }
    }

    private int countColors() {
        String colors = FileUtil.readFileIfExist(WorkspacePathManager.b(sc_id) + "/files/resource/values/colors.xml");
        int count = 0;
        int index = 0;
        while ((index = colors.indexOf("<color ", index)) >= 0) {
            count++;
            index++;
        }
        return count;
    }

    private void showAiLayoutLoadingDialog(int titleResId, String subtitle) {
        dismissAiLayoutLoadingDialog();

        View loadingView = getLayoutInflater().inflate(R.layout.dialog_ai_layout_loading, null);
        aiLayoutLoadingTitle = loadingView.findViewById(R.id.text_loading_title);
        aiLayoutLoadingSubtitle = loadingView.findViewById(R.id.text_loading_subtitle);
        if (aiLayoutLoadingTitle != null) {
            aiLayoutLoadingTitle.setText(titleResId);
        }
        if (aiLayoutLoadingSubtitle != null) {
            aiLayoutLoadingSubtitle.setText(subtitle);
        }

        aiLayoutLoadingDialog = new MaterialAlertDialogBuilder(this)
                .setView(loadingView)
                .setCancelable(false)
                .create();

        if (!isFinishing() && !isDestroyed()) {
            aiLayoutLoadingDialog.show();
        }
    }

    private void updateAiLayoutLoadingDialog(String subtitle) {
        runOnUiThread(() -> {
            if (aiLayoutLoadingSubtitle != null) {
                aiLayoutLoadingSubtitle.setText(subtitle);
            }
        });
    }

    private void dismissAiLayoutLoadingDialog() {
        runOnUiThread(() -> {
            try {
                if (aiLayoutLoadingDialog != null && aiLayoutLoadingDialog.isShowing()) {
                    aiLayoutLoadingDialog.dismiss();
                }
            } catch (Exception ignored) {
            } finally {
                aiLayoutLoadingDialog = null;
                aiLayoutLoadingTitle = null;
                aiLayoutLoadingSubtitle = null;
            }
        });
    }

    /**
     * Canvas tools of the layout editor (Design/Blueprint, relation helpers). They live in this small
     * menu so nothing covers the canvas.
     */
    private void showCanvasTools(View anchor) {
        if (viewTabAdapter == null || viewTabAdapter.viewEditor == null) return;
        ViewEditor editor = viewTabAdapter.viewEditor;
        PopupMenu popup = new PopupMenu(this, anchor);
        Menu menu = popup.getMenu();
        menu.add(1, 1, 0, R.string.design_canvas_mode_design).setIcon(R.drawable.ic_mtrl_screen);
        menu.add(1, 2, 1, R.string.design_relations_blueprint).setIcon(R.drawable.ic_mtrl_blueprint);
        menu.setGroupCheckable(1, true, true);
        menu.findItem(editor.isBlueprint() ? 2 : 1).setChecked(true);
        menu.add(2, 3, 2, R.string.design_canvas_show_all_relations).setIcon(R.drawable.ic_mtrl_visibility)
                .setCheckable(true).setChecked(editor.isShowingAllRelations()).setEnabled(!editor.isBlueprint());
        boolean relations = editor.canEditSelectionRelations();
        menu.add(3, 4, 3, R.string.design_relations_center_horizontal).setIcon(R.drawable.ic_mtrl_align_horizontal_center).setEnabled(relations);
        menu.add(3, 5, 4, R.string.design_relations_center_vertical).setIcon(R.drawable.ic_mtrl_align_vertical_center).setEnabled(relations);
        menu.add(3, 6, 5, R.string.design_relations_clear).setIcon(R.drawable.ic_mtrl_link_off).setEnabled(relations);
        popup.setForceShowIcon(true);
        // The button stays highlighted while the canvas is in Blueprint mode.

        popup.setOnDismissListener(m -> btnCanvasTools.setChecked(editor.isBlueprint()));
        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1 -> editor.setBlueprint(false);
                case 2 -> editor.setBlueprint(true);
                case 3 -> editor.setShowAllRelations(!editor.isShowingAllRelations());
                case 4 -> editor.centerSelection(true);
                case 5 -> editor.centerSelection(false);
                case 6 -> editor.clearSelectionRelations();
                default -> {
                    return false;
                }
            }
            btnCanvasTools.setChecked(editor.isBlueprint());
            return true;
        });
        popup.show();
    }

    private void resetRootLayout() {
        if (projectFile == null) return;
        String xmlName = projectFile.getXmlName();
        try {
            var rootLayoutManager = new InjectRootLayoutManager(sc_id);
            rootLayoutManager.set(xmlName, InjectRootLayoutManager.getDefaultRootLayout());
            
            if (viewTabAdapter != null) {
                viewTabAdapter.i();
                refreshViewTabAdapter();
            }
            SketchwareUtil.toast("Root layout reset to default");
        } catch (Exception e) {
            SketchwareUtil.toastError("Failed to reset root: " + e.getMessage());
        }
    }

    private void generateAndApplyLayoutAsync(String prompt, boolean editing, String rootPreference, String referenceNotes, List<Uri> referenceImageUris) {
        if (projectFile == null) {
            dismissAiLayoutLoadingDialog();
            showAiLayoutErrorDialog(getString(R.string.ai_layout_generator_error_no_file));
            return;
        }
        List<Uri> referenceImageUrisSnapshot = referenceImageUris == null ? new ArrayList<>() : new ArrayList<>(referenceImageUris);
        String xmlName = projectFile.getXmlName();
        // Snapshot of the editor state, taken on the main thread.

        ArrayList<ViewBean> currentViews = new ArrayList<>();
        for (ViewBean bean : ProjectDataManagerRegistry.a(sc_id).d(xmlName)) currentViews.add(bean.clone());
        InjectRootLayoutManager.Root currentRoot = new InjectRootLayoutManager(sc_id).getLayoutByFileName(xmlName);
        new Thread(() -> {
            try {
                pro.sketchware.ia.LayoutHistoryManager historyManager =
                        new pro.sketchware.ia.LayoutHistoryManager(getApplicationContext());
                List<pro.sketchware.ia.LayoutHistoryManager.HistoryEntry> history =
                        historyManager.getHistory(sc_id, xmlName);

                updateAiLayoutLoadingDialog(getString(R.string.ai_layout_generator_reading_context));
                List<String> referenceImageDataUrls = buildReferenceImageDataUrls(referenceImageUrisSnapshot);
                pro.sketchware.ia.layout.LayoutProjectContext baseContext = pro.sketchware.ia.layout.LayoutProjectContext.read(
                        sc_id, xmlName, "", referenceNotes, referenceImageDataUrls);
                pro.sketchware.ia.layout.LayoutComponentRegistry registry =
                        new pro.sketchware.ia.layout.LayoutComponentRegistry(baseContext.appCompat, baseContext.material3);
                String currentSpec = "";
                if (editing && !currentViews.isEmpty()) {
                    currentSpec = new pro.sketchware.ia.layout.LayoutSpecExporter(sc_id, registry)
                            .export(currentRoot.getClassName(), currentRoot.getAttributes(), currentViews);
                }
                pro.sketchware.ia.layout.LayoutProjectContext projectContext = pro.sketchware.ia.layout.LayoutProjectContext.read(
                        sc_id, xmlName, currentSpec, referenceNotes, referenceImageDataUrls);

                updateAiLayoutLoadingDialog(getString(R.string.ai_layout_generator_loading_subtitle));
                pro.sketchware.ia.GeradorDeLayout.Result generated = new pro.sketchware.ia.GeradorDeLayout(
                        prompt, editing, rootPreference, projectContext, registry, history).generate();
                ParsedGeneratedLayout generatedLayout = prepareGeneratedLayout(generated.xml);
                // Generated texts become string resources owned by each widget, exactly like dropped widgets.

                ProjectStrings.externalize(sc_id, generatedLayout.parsedLayout, true);

                updateAiLayoutLoadingDialog(getString(R.string.ai_layout_generator_loading_applying));

                runOnUiThread(() -> {
                    try {
                        var rootLayoutManager = new InjectRootLayoutManager(sc_id);
                        rootLayoutManager.set(xmlName, InjectRootLayoutManager.toRoot(generatedLayout.rootAttributes));

                        var bean = new HistoryViewBean();
                        bean.actionOverride(generatedLayout.parsedLayout, ProjectDataManagerRegistry.a(sc_id).d(xmlName));
                        var cc = ViewHistoryManager.c(sc_id);
                        if (!cc.c.containsKey(xmlName)) {
                            cc.e(xmlName);
                        }
                        cc.a(xmlName);
                        cc.a(xmlName, bean);

                        ProjectDataManagerRegistry.a(sc_id).c.put(xmlName, generatedLayout.parsedLayout);

                        if (viewTabAdapter != null) {
                            viewTabAdapter.i();
                            refreshViewTabAdapter();
                        }

                        SketchwareUtil.toast(getString(R.string.ai_layout_generator_success, xmlName));
                        try {
                            historyManager.saveHistoryEntry(sc_id, xmlName, prompt, generated.spec);
                        } catch (Exception e) {
                            Log.e("DesignActivity", "Failed to save the AI layout history", e);
                        }
                    } catch (Exception parseExp) {
                        showAiLayoutErrorDialog(getString(
                                R.string.ai_layout_generator_error_apply,
                                getAiLayoutErrorDetail(parseExp)
                        ));
                    } finally {
                        dismissAiLayoutLoadingDialog();
                    }
                });
            } catch (Exception e) {
                dismissAiLayoutLoadingDialog();
                showAiLayoutErrorDialog(getString(
                        R.string.ai_layout_generator_error_generate,
                        getAiLayoutErrorDetail(e)
                ));
            }
        }).start();
    }

    private void showAiLayoutErrorDialog(String message) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            String safeMessage = message == null || message.trim().isEmpty()
                    ? getString(R.string.common_error_an_error_occurred)
                    : message;
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.ai_layout_generator_error_dialog_title)
                    .setMessage(safeMessage)
                    .setPositiveButton(R.string.common_word_copy, (dialog, which) -> {
                        ClipboardManager clipboardManager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (clipboardManager != null) {
                            clipboardManager.setPrimaryClip(ClipData.newPlainText(
                                    getString(R.string.ai_layout_generator_error_dialog_title),
                                    safeMessage
                            ));
                        }
                    })
                    .setNegativeButton(R.string.common_word_close, null)
                    .show();
        });
    }

    private String getAiLayoutErrorDetail(Throwable throwable) {
        if (throwable == null) {
            return getString(R.string.common_error_an_error_occurred);
        }

        String message = throwable.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return getString(R.string.common_error_an_error_occurred);
        }

        String trimmed = message.trim();
        if ("A resposta da IA não retornou XML utilizável.".equals(trimmed)
                || "The AI response did not return usable XML.".equals(trimmed)) {
            return getString(R.string.ai_layout_generator_error_unusable_xml);
        }

        return trimmed;
    }

    private String getReferenceImageDisplayName(Uri uri) {
        if (uri == null) {
            return "";
        }
        String path = uri.getLastPathSegment();
        if (path == null || path.trim().isEmpty()) {
            return uri.toString();
        }
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private void updateAiLayoutReferenceImagePreview() {
        if (aiLayoutReferenceImageLabel != null) {
            if (aiLayoutReferenceImageUris.isEmpty()) {
                aiLayoutReferenceImageLabel.setText(R.string.ai_layout_generator_reference_image_none);
            } else if (aiLayoutReferenceImageUris.size() == 1) {
                aiLayoutReferenceImageLabel.setText(getString(
                        R.string.ai_layout_generator_reference_image_selected,
                        getReferenceImageDisplayName(aiLayoutReferenceImageUris.get(0))
                ));
            } else {
                aiLayoutReferenceImageLabel.setText(getString(
                        R.string.ai_layout_generator_reference_images_selected,
                        aiLayoutReferenceImageUris.size()
                ));
            }
        }

        if (aiLayoutReferenceImagePreviewList == null) {
            return;
        }

        aiLayoutReferenceImagePreviewList.removeAllViews();
        aiLayoutReferenceImagePreviewList.setVisibility(aiLayoutReferenceImageUris.isEmpty() ? View.GONE : View.VISIBLE);
        for (Uri uri : aiLayoutReferenceImageUris) {
            CircleImageView imageView = new CircleImageView(this);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(50), dp(50));
            params.setMarginEnd(dp(8));
            imageView.setLayoutParams(params);
            imageView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            imageView.setContentDescription(getReferenceImageDisplayName(uri));
            imageView.setImageURI(uri);
            aiLayoutReferenceImagePreviewList.addView(imageView);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private List<String> buildReferenceImageDataUrls(List<Uri> uris) {
        List<String> images = new ArrayList<>();
        if (uris == null) return images;
        for (Uri uri : uris) {
            if (images.size() >= 3 || uri == null) break;
            try (InputStream input = getContentResolver().openInputStream(uri);
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                if (input == null) continue;
                byte[] buffer = new byte[8192];
                int read;
                int total = 0;
                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > 4 * 1024 * 1024) {
                        throw new java.io.IOException("Reference image exceeds 4 MB");
                    }
                    output.write(buffer, 0, read);
                }
                String mime = getContentResolver().getType(uri);
                if (mime == null || !mime.startsWith("image/")) mime = "image/jpeg";
                images.add("data:" + mime + ";base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP));
            } catch (Exception e) {
                Log.e("DesignActivity", "Failed to prepare AI reference image", e);
            }
        }
        return images;
    }

    private android.util.Pair<String, java.util.Map<String, String>> sanitizeGeneratedRoot(android.util.Pair<String, java.util.Map<String, String>> rootAttributes) {
        if (rootAttributes == null || rootAttributes.first == null || rootAttributes.first.trim().isEmpty()) {
            InjectRootLayoutManager.Root defaultRoot = InjectRootLayoutManager.getDefaultRootLayout();
            return android.util.Pair.create("LinearLayout", new LinkedHashMap<>(defaultRoot.getAttributes()));
        }
        Map<String, String> sanitized = new LinkedHashMap<>();
        if (rootAttributes.second != null) {
            for (Map.Entry<String, String> entry : rootAttributes.second.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().startsWith("xmlns")) {
                    sanitized.put(entry.getKey().trim(), entry.getValue());
                }
            }
        }
        sanitized.put("android:layout_width", "match_parent");
        sanitized.put("android:layout_height", "match_parent");
        return android.util.Pair.create(rootAttributes.first, sanitized);
    }

    private static class ParsedGeneratedLayout {
        ArrayList<com.besome.sketch.beans.ViewBean> parsedLayout;
        android.util.Pair<String, java.util.Map<String, String>> rootAttributes;

        ParsedGeneratedLayout(ArrayList<com.besome.sketch.beans.ViewBean> parsedLayout, android.util.Pair<String, java.util.Map<String, String>> rootAttributes) {
            this.parsedLayout = parsedLayout;
            this.rootAttributes = rootAttributes;
        }
    }

    private ParsedGeneratedLayout prepareGeneratedLayout(String xml) throws Exception {
        pro.sketchware.tools.ViewBeanParser parser = new pro.sketchware.tools.ViewBeanParser(xml);
        parser.setSkipRoot(true);
        ArrayList<com.besome.sketch.beans.ViewBean> parsedLayout = parser.parse();
        if (parsedLayout == null || parsedLayout.isEmpty()) {
            throw new java.io.IOException("The AI response did not contain editable views.");
        }
        android.util.Pair<String, java.util.Map<String, String>> rootAttributes = sanitizeGeneratedRoot(parser.getRootAttributes());
        return new ParsedGeneratedLayout(parsedLayout, rootAttributes);
    }

    @Override
    public void onPostCreate(Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        k();

        HashMap<String, Object> projectInfo = RecentProjectsRegistry.b(sc_id);
        getSupportActionBar().setTitle(MapValueUtils.c(projectInfo, "my_ws_name"));
        q = new ProjectWorkspaceManager(getApplicationContext(), WorkspacePathManager.d(sc_id), projectInfo);

        try {
            ProjectLoader projectLoader = new ProjectLoader(this, savedInstanceState);
            projectLoader.execute();
        } catch (Exception e) {
            crashlytics.log("ProjectLoader failed");
            crashlytics.recordException(e);
        } finally {
            SystemLogPrinter.stop();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!isStoragePermissionGranted()) {
            finish();
        }

        long freeMegabytes = DeviceEnvironmentUtils.c();
        if (freeMegabytes < 100L && freeMegabytes > 0L) {
            warnAboutInsufficientStorageSpace();
        }
    }

    @Override
    public void onSaveInstanceState(Bundle outState) {
        outState.putString("sc_id", sc_id);
        outState.putBoolean(STATE_WAITING_FOR_RECOVERY, B);
        super.onSaveInstanceState(outState);
        if (!isStoragePermissionGranted()) {
            finish();
        }

        if (!B) {
            UnsavedChangesSaver unsavedChangesSaver = new UnsavedChangesSaver(this);
            unsavedChangesSaver.execute();
        }
    }

    @Override
    public void onClick(View view) {
        if (view.getId() == R.id.file_name_container) {
            if (viewPager.getCurrentItem() == 0) {
                showAvailableViews();
            } else {
                showAvailableJavaFiles();
            }
        }
    }

    /**
     * Show a dialog asking about saving the project before quitting.
     */
    private void showSaveBeforeQuittingDialog() {
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(this);
        dialog.setTitle(Helper.getResString(R.string.design_quit_title_exit_projet));
        dialog.setIcon(R.drawable.ic_mtrl_exit);
        dialog.setMessage(Helper.getResString(R.string.design_quit_message_confirm_save));
        dialog.setPositiveButton(Helper.getResString(R.string.design_quit_button_save_and_exit), (v, which) -> {
            if (!EditorViewUtils.a()) {
                v.dismiss();
                try {
                    saveChangesAndCloseProject();
                } catch (Exception e) {
                    crashlytics.recordException(e);
                    h();
                }
            }
        });
        dialog.setNegativeButton(Helper.getResString(R.string.common_word_exit), (v, which) -> {
            if (!EditorViewUtils.a()) {
                v.dismiss();
                try {
                    k();
                    DiscardChangesProjectCloser discardChangesProjectCloser = new DiscardChangesProjectCloser(this);
                    discardChangesProjectCloser.execute();
                } catch (Exception e) {
                    crashlytics.recordException(e);
                    h();
                }
            }
        });
        dialog.setNeutralButton(Helper.getResString(R.string.common_word_cancel), null);
        dialog.show();
    }

    /**
     * Show a dialog warning the user about low free space.
     */
    private void warnAboutInsufficientStorageSpace() {
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(this);
        dialog.setTitle(Helper.getResString(R.string.common_word_warning));
        dialog.setIcon(R.drawable.break_warning_96_red);
        dialog.setMessage(Helper.getResString(R.string.common_message_insufficient_storage_space));
        dialog.setPositiveButton(Helper.getResString(R.string.common_word_ok), null);
        dialog.show();
    }

    /**
     * Extrai o valor de um atributo XML do layout
     * @param xml O código XML do layout
     * @param attribute O nome do atributo a ser extraído (ex: "android:textColor")
     * @return O valor do atributo ou null se não encontrado
     */
    private String extractAttribute(String xml, String attribute) {
        try {
            int start = xml.indexOf(attribute + "=\"");
            if (start < 0) return null;
            
            start += attribute.length() + 2;
            int end = xml.indexOf("\"", start);
            if (end < 0) return null;
            
            return xml.substring(start, end);
        } catch (Exception e) {
            return null;
        }
    }

    private void askIfToRestoreOldUnsavedProjectData() {
        B = true;
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(this);
        dialog.setIcon(R.drawable.ic_mtrl_history);
        dialog.setTitle(Helper.getResString(R.string.design_restore_data_title));
        dialog.setMessage(Helper.getResString(R.string.design_restore_data_message_confirm));
        // Handle the positive button explicitly: a failed restore should keep the dialog
        // open and autosave paused, instead of overwriting the existing recovery data.
        dialog.setPositiveButton(Helper.getResString(R.string.common_word_restore), null);
        dialog.setNegativeButton(Helper.getResString(R.string.common_word_no), (v, which) -> B = false);
        dialog.setCancelable(false);
        var restoreDialog = dialog.create();
        restoreDialog.setOnShowListener(ignored -> restoreDialog.getButton(DialogInterface.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    try {
                        restoreUnsavedProjectData();
                        B = false;
                        restoreDialog.dismiss();
                    } catch (RuntimeException e) {
                        crashlytics.recordException(e);
                        SketchwareUtil.toastError(getString(R.string.common_error_an_error_occurred));
                        // Loading may have changed some managers before the failure. Leave
                        // the editor without autosaving that partial state if they decline a retry.
                        var exit = restoreDialog.getButton(DialogInterface.BUTTON_NEGATIVE);
                        exit.setText(R.string.common_word_exit);
                        exit.setOnClickListener(button -> {
                            restoreDialog.dismiss();
                            finish();
                        });
                    }
                }));
        restoreDialog.show();
    }

    private void restoreUnsavedProjectData() {
        String selectedXml = projectFile == null ? null : projectFile.getXmlName();
        boolean g = ProjectDataManagerRegistry.c(sc_id).g();
        boolean g2 = ProjectDataManagerRegistry.b(sc_id).g();
        boolean q = ProjectDataManagerRegistry.d(sc_id).q();
        boolean d = ProjectDataManagerRegistry.a(sc_id).d();
        boolean c = ProjectDataManagerRegistry.a(sc_id).c();
        if (g) {
            ProjectDataManagerRegistry.c(sc_id).h();
        }
        if (g2) {
            ProjectDataManagerRegistry.b(sc_id).h();
        }
        if (q) {
            ProjectDataManagerRegistry.d(sc_id).r();
        }
        if (d) {
            ProjectDataManagerRegistry.a(sc_id).h();
        }
        if (c) {
            ProjectDataManagerRegistry.a(sc_id).f();
        }
        if (g) {
            ProjectDataManagerRegistry.b(sc_id).a(ProjectDataManagerRegistry.c(sc_id));
            ProjectDataManagerRegistry.a(sc_id).a(ProjectDataManagerRegistry.c(sc_id).d());
        }
        if (g2 || g) {
            ProjectDataManagerRegistry.a(sc_id).a(ProjectDataManagerRegistry.b(sc_id));
        }
        if (q) {
            ProjectDataManagerRegistry.a(sc_id).c(ProjectDataManagerRegistry.d(sc_id));
            ProjectDataManagerRegistry.a(sc_id).a(ProjectDataManagerRegistry.d(sc_id));
        }
        // The file manager may have replaced its beans when reading the snapshot.
        projectFile = selectedXml == null ? null : ProjectDataManagerRegistry.b(sc_id).b(selectedXml);
        if (projectFile == null) {
            projectFile = getDefaultProjectFile();
        }
        refresh();
    }

    private void showCurrentActivitySrcCode() {
        if (projectFile == null) return;
        k();
        new Thread(() -> {
            var filename = Helper.getText(fileName);
            var code = new ProjectWorkspaceManager(getApplicationContext(), sc_id).getFileSrc(filename, ProjectDataManagerRegistry.b(sc_id), ProjectDataManagerRegistry.a(sc_id), ProjectDataManagerRegistry.c(sc_id));
            runOnUiThread(() -> {
                if (isFinishing()) return;
                h();
                if (code.isEmpty()) {
                    SketchwareUtil.toast("Failed to generate source.");
                    return;
                }
                var scheme = filename.endsWith(".xml") ? CodeViewerActivity.SCHEME_XML : CodeViewerActivity.SCHEME_JAVA;
                launchActivity(CodeViewerActivity.class, null, new Pair<>("code", code), new Pair<>("sc_id", sc_id), new Pair<>("scheme", scheme));
            });
        }).start();
    }

    private void showAvailableJavaFiles() {
        var dialog = new MaterialAlertDialogBuilder(this).create();
        dialog.setTitle(R.string.design_file_selector_title_java);
        dialog.setIcon(R.drawable.ic_mtrl_java);
        View customView = pro.sketchware.core.ViewInflationUtils.a(this, R.layout.file_selector_popup_select_java);
        RecyclerView recyclerView = customView.findViewById(R.id.file_list);
        recyclerView.setLayoutManager(new LinearLayoutManager(getApplicationContext(), RecyclerView.VERTICAL, false));
        var adapter = new JavaFileAdapter(sc_id);
        adapter.setOnItemClickListener(projectFileBean -> {
            projectFile = projectFileBean;
            refreshFileSelector();
            refreshEventTabAdapter();
            refreshComponentTabAdapter();
            dialog.dismiss();
        });
        recyclerView.setAdapter(adapter);
        dialog.setView(customView);
        dialog.show();
    }

    private void showAvailableViews() {
        Intent intent = new Intent(getApplicationContext(), ViewSelectorActivity.class);
        intent.putExtra("sc_id", sc_id);
        intent.putExtra("current_xml", projectFile.getXmlName());
        intent.putExtra("is_custom_view", projectFile.fileType == 1 || projectFile.fileType == 2);
        changeOpenFile.launch(intent);
    }

    /**
     * Opens {@link ViewCodeEditorActivity}.
     */
    void toViewCodeEditor() {
        if (projectFile == null) return;
        k();
        new Thread(() -> {
            String filename = Helper.getText(fileName);
            // var ProjectWorkspaceManager = new ProjectWorkspaceManager(getApplicationContext(), sc_id);

            var xmlGenerator = new LayoutXmlGenerator(q.N, projectFile);
            var projectDataManager = ProjectDataManagerRegistry.a(sc_id);
            var viewBeans = projectDataManager.d(filename);
            var viewFab = projectDataManager.h(filename);
            xmlGenerator.setExcludeAppCompat(true);
            xmlGenerator.a(pro.sketchware.utility.ViewHierarchy.sorted(viewBeans), viewFab);
            String content = xmlGenerator.b();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                h();
                launchActivity(ViewCodeEditorActivity.class, openViewCodeEditor, new Pair<>("title", filename), new Pair<>("content", content));
            });
        }).start();
    }

    /**
     * Opens {@link LogReaderActivity}.
     */
    void toLogReader() {
        Intent intent = new Intent(getApplicationContext(), LogReaderActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra("sc_id", sc_id);
        startActivity(intent);
    }

    /**
     * Opens {@link ManageCollectionActivity}.
     */
    void toCollectionManager() {
        launchActivity(ManageCollectionActivity.class, openCollectionManager);
    }

    /**
     * Opens {@link AndroidManifestInjection}.
     */
    void toAndroidManifestManager() {
        if (projectFile == null) return;
        launchActivity(AndroidManifestInjection.class, null, new Pair<>("file_name", currentJavaFileName));
    }

    /**
     * Opens {@link ManageAppCompatActivity}.
     */
    void toAppCompatInjectionManager() {
        if (projectFile == null) return;
        launchActivity(ManageAppCompatActivity.class, null, new Pair<>("file_name", projectFile.getXmlName()));
    }

    /**
     * Opens {@link ManageAssetsActivity}.
     */
    void toAssetManager() {
        launchActivity(ManageAssetsActivity.class, null);
    }

    /**
     * Shows a {@link CustomBlocksDialog}.
     */
    void toCustomBlocksViewer() {
        new CustomBlocksDialog().show(this, sc_id);
    }

    /**
     * Opens {@link ManageJavaActivity}.
     */
    void toJavaManager() {
        launchActivity(ManageJavaActivity.class, null, new Pair<>("pkgName", q.packageName));
    }

    /**
     * Opens {@link ManagePermissionActivity}.
     */
    void toPermissionManager() {
        launchActivity(ManagePermissionActivity.class, null);
    }

    /**
     * Opens {@link ManageProguardActivity}.
     */
    void toProguardManager() {
        launchActivity(ManageProguardActivity.class, null);
    }

    /**
     * Opens {@link ManageResourceActivity}.
     */
    void toResourceManager() {
        launchActivity(ManageResourceActivity.class, openResourcesManager);
    }

    /**
     * Opens {@link ResourcesEditorActivity}.
     */
    void toResourceEditor() {
        launchActivity(ResourcesEditorActivity.class, openResourcesManager);
    }

    /**
     * Opens {@link ManageStringFogFragment}.
     */
    void toStringFogManager() {
        var fragmentManager = getSupportFragmentManager();
        if (fragmentManager.findFragmentByTag("stringFogFragment") == null) {
            var bottomSheet = new ManageStringFogFragment();
            bottomSheet.show(fragmentManager, "stringFogFragment");
        }
    }

    /**
     * Opens {@link ManageFontActivity}.
     */
    void toFontManager() {
        launchActivity(ManageFontActivity.class, null);
    }

    /**
     * Opens {@link ManageImageActivity}.
     */
    void toImageManager() {
        launchActivity(ManageImageActivity.class, openImageManager);
    }

    /**
     * Opens {@link ManageLottieActivity}.
     */
    void toLottieManager() {
        launchActivity(ManageLottieActivity.class, null);
    }

    /**
     * Opens {@link ManageLibraryActivity}.
     */
    void toLibraryManager() {
        launchActivity(ManageLibraryActivity.class, openLibraryManager);
    }

    /**
     * Opens {@link ManageViewActivity}.
     */
    void toViewManager() {
        launchActivity(ManageViewActivity.class, openViewManager);
    }

    /**
     * Opens {@link ManageSoundActivity}.
     */
    void toSoundManager() {
        launchActivity(ManageSoundActivity.class, null);
    }

    /**
     * Opens {@link SrcViewerActivity}.
     */
    void toSourceCodeViewer() {
        launchActivity(SrcViewerActivity.class, null, new Pair<>("current", Helper.getText(fileName)));
    }

    /**
     * Opens {@link ManageXMLCommandActivity}.
     */
    void toXMLCommandManager() {
        launchActivity(ManageXMLCommandActivity.class, null);
    }

    @SafeVarargs
    private void launchActivity(Class<? extends Activity> toLaunch, ActivityResultLauncher<Intent> optionalLauncher, Pair<String, String>... extras) {
        Intent intent = new Intent(getApplicationContext(), toLaunch);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra("sc_id", sc_id);
        for (Pair<String, String> extra : extras) {
            intent.putExtra(extra.first, extra.second);
        }

        if (optionalLauncher == null) {
            startActivity(intent);
        } else {
            optionalLauncher.launch(intent);
        }
    }

    private abstract static class BaseTask {
        protected final WeakReference<DesignActivity> activityRef;

        protected BaseTask(DesignActivity activity) {
            activityRef = new WeakReference<>(activity);
        }

        protected DesignActivity getActivity() {
            return activityRef.get();
        }
    }

    private static class BuildTask extends BaseTask implements BuildProgressReceiver {
        public static final String ACTION_CANCEL_BUILD = "com.besome.sketch.design.ACTION_CANCEL_BUILD";
        private static final String CHANNEL_ID = "build_notification_channel";
        private final ExecutorService executorService = Executors.newSingleThreadExecutor();
        private final NotificationManager notificationManager;
        private final int notificationId = 1;
        private final MaterialButton btnRun;
        private final MaterialButton btnOptions;
        private final LinearLayout progressContainer;
        private final TextView progressText;
        private final LinearProgressIndicator progressBar;
        public volatile boolean canceled;
        private volatile boolean isBuildFinished;
        private boolean isShowingNotification = false;

        public BuildTask(DesignActivity activity) {
            super(activity);
            notificationManager = (NotificationManager) activity.getSystemService(Context.NOTIFICATION_SERVICE);
            btnRun = activity.btnRun;
            btnOptions = activity.btnOptions;
            progressContainer = activity.findViewById(R.id.progress_container);
            progressText = activity.findViewById(R.id.progress_text);
            progressBar = activity.findViewById(R.id.progress);
        }

        public void execute() {
            onPreExecute();
            executorService.execute(this::doInBackground);
        }

        private void onPreExecute() {
            DesignActivity activity = getActivity();
            if (activity == null) return;

            activity.runOnUiThread(() -> {
                updateRunButton(true);
                activity.r.a("P1I10", true);
                activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

                maybeShowNotification();
            });
        }

        private void doInBackground() {
            DesignActivity activity = getActivity();
            if (activity == null) return;

            try {
                var q = activity.q;
                var sc_id = DesignActivity.sc_id;
                onProgress("Deleting temporary files...", 1);
                FileUtil.deleteFile(q.projectMyscPath);

                q.c(activity.getApplicationContext());
                q.a();
                q.a(activity.getApplicationContext(), WorkspacePathManager.e("600"));
                if (ProjectMapUtils.getBoolean(RecentProjectsRegistry.b(sc_id), "custom_icon")) {
                    q.aa(WorkspacePathManager.e() + File.separator + sc_id + File.separator + "mipmaps");
                    if (ProjectMapUtils.getBoolean(RecentProjectsRegistry.b(sc_id), "isIconAdaptive", false)) {
                        q.createLauncherIconXml("""
                                <?xml version="1.0" encoding="utf-8"?>
                                <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android" >

                                <background android:drawable="@mipmap/ic_launcher_background"/>
                                <foreground android:drawable="@mipmap/ic_launcher_foreground"/>
                                <monochrome android:drawable="@mipmap/ic_launcher_monochrome"/>
                                </adaptive-icon>""");
                    } else {
                        q.a(WorkspacePathManager.e() + File.separator + sc_id + File.separator + "icon.png");
                    }
                }

                onProgress("Generating source code...", 2);
                ProjectResourceManager resourceManager = ProjectDataManagerRegistry.d(sc_id);
                resourceManager.b(q.resDirectoryPath + File.separator + "drawable-xhdpi");
                resourceManager = ProjectDataManagerRegistry.d(sc_id);
                resourceManager.c(q.resDirectoryPath + File.separator + "raw");
                resourceManager = ProjectDataManagerRegistry.d(sc_id);
                resourceManager.a(q.assetsPath + File.separator + "fonts");

                ProjectBuilder builder = new ProjectBuilder(this, activity.getApplicationContext(), q);

                var fileManager = ProjectDataManagerRegistry.b(sc_id);
                var dataManager = ProjectDataManagerRegistry.a(sc_id);
                var libraryManager = ProjectDataManagerRegistry.c(sc_id);
                q.a(libraryManager, fileManager, dataManager);
                builder.buildBuiltInLibraryInformation();
                q.b(fileManager, dataManager, libraryManager, builder.getBuiltInLibraryManager());
                q.f();
                q.e();

                builder.maybeExtractAapt2();
                if (canceled) {
                    return;
                }

                onProgress("Extracting built-in libraries...", 3);
                BuiltInLibraries.extractCompileAssets(this);
                if (canceled) {
                    return;
                }

                onProgress("AAPT2 is running...", 8);
                builder.compileResources();
                if (canceled) {
                    return;
                }

                onProgress("Generating view binding...", 11);
                builder.generateViewBinding();
                if (canceled) {
                    return;
                }

                KotlinCompilerBridge.compileKotlinCodeIfPossible(this, builder);
                if (canceled) {
                    return;
                }

                onProgress("Java is compiling...", 13);
                builder.compileJavaCode();
                if (canceled) {
                    return;
                }

                StringfogHandler stringfogHandler = new StringfogHandler(sc_id);
                stringfogHandler.start(this, builder);
                if (canceled) {
                    return;
                }

                ProguardHandler proguardHandler = new ProguardHandler(sc_id);
                proguardHandler.start(this, builder);
                if (canceled) {
                    return;
                }

                onProgress(builder.getDxRunningText(), 17);
                builder.createDexFilesFromClasses();
                if (canceled) {
                    return;
                }

                onProgress("Merging DEX files...", 18);
                builder.getDexFilesReady();
                if (canceled) {
                    return;
                }

                onProgress("Building APK...", 19);
                builder.buildApk();
                if (canceled) {
                    return;
                }

                onProgress("Signing APK...", 20);
                builder.signDebugApk();
                if (canceled) {
                    return;
                }

                activity.installBuiltApk();
                isBuildFinished = true;
            } catch (MissingFileException e) {
                isBuildFinished = true;
                activity.runOnUiThread(() -> {
                    boolean isMissingDirectory = e.isMissingDirectory();

                    MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(activity);
                    if (isMissingDirectory) {
                        dialog.setTitle("Missing directory detected");
                        dialog.setMessage("A directory important for building is missing. " +
                                "Sketchware IA can try creating " + e.getMissingFile().getAbsolutePath() +
                                " if you'd like to.");
                        dialog.setNeutralButton("Create", (v, which) -> {
                            v.dismiss();
                            if (!e.getMissingFile().mkdirs()) {
                                SketchwareUtil.toastError("Failed to create directory / directories!");
                            }
                        });
                    } else {
                        dialog.setTitle("Missing file detected");
                        dialog.setMessage("A file needed for building is missing. " +
                                "Put the correct file back to " + e.getMissingFile().getAbsolutePath() +
                                " and try building again.");
                    }
                    dialog.setPositiveButton("Dismiss", null);
                    dialog.show();
                });
            } catch (ProjectResourceStore ProjectResourceStore) {
                isBuildFinished = true;
                activity.indicateCompileErrorOccurred(ProjectResourceStore.getMessage());
            } catch (Throwable tr) {
                isBuildFinished = true;
                LogUtil.e("DesignActivity$BuildTask", "Failed to build project", tr);
                activity.indicateCompileErrorOccurred(Log.getStackTraceString(tr));
            } finally {
                activity.runOnUiThread(this::onPostExecute);
            }
        }

        @Override
        public void onProgress(String progress, int step) {
            int totalSteps = 20;

            DesignActivity activity = getActivity();
            if (activity == null) return;

            activity.runOnUiThread(() -> {
                progressBar.setIndeterminate(step == -1);
                if (!canceled) {
                    updateNotification(progress + " (" + step + " / " + totalSteps + ")");
                }
                progressText.setText(progress);
                var progressInt = (step * 100) / totalSteps;
                progressBar.setProgress(progressInt, true);
                Log.d("DesignActivity$BuildTask", step + " / " + totalSteps);
            });
        }

        private void onPostExecute() {
            DesignActivity activity = getActivity();
            if (activity == null) return;

            activity.runOnUiThread(() -> {
                if (!activity.isDestroyed()) {
                    if (isShowingNotification) {
                        notificationManager.cancel(notificationId);
                        isShowingNotification = false;
                    }
                    updateRunButton(false);
                    activity.updateBottomMenu();
                    activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }
            });
        }

        public void cancelBuild() {
            canceled = true;
            onProgress("Canceling build...", -1);
            if (isShowingNotification) {
                notificationManager.cancel(notificationId);
                isShowingNotification = false;
            }
            DesignActivity activity = getActivity();
            if (activity != null) {
                activity.runOnUiThread(() -> {
                    activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                });
            }
        }

        private void maybeShowNotification() {
            DesignActivity activity = getActivity();
            if (activity == null) return;

            if (!isShowingNotification) {
                createNotificationChannelIfNeeded();

                NotificationCompat.Builder builder = new NotificationCompat.Builder(activity, CHANNEL_ID)
                        .setSmallIcon(R.drawable.ic_mtrl_code)
                        .setContentTitle("Building project")
                        .setContentText("Starting build...")
                        .setOngoing(true)
                        .setProgress(0, 0, true)
                        .addAction(R.drawable.ic_cancel_white_96dp, "Cancel build", getCancelPendingIntent());

                notificationManager.notify(notificationId, builder.build());
                isShowingNotification = true;
            }
        }

        private void updateNotification(String progress) {
            DesignActivity activity = getActivity();
            if (activity == null) return;

            NotificationCompat.Builder builder = new NotificationCompat.Builder(activity, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_mtrl_code)
                    .setContentTitle("Building project")
                    .setContentText(progress)
                    .setOngoing(true)
                    .setProgress(0, 0, true)
                    .addAction(R.drawable.ic_cancel_white_96dp, "Cancel Build", getCancelPendingIntent());

            notificationManager.notify(notificationId, builder.build());
        }

        private PendingIntent getCancelPendingIntent() {
            DesignActivity activity = getActivity();
            if (activity == null) return null;

            Intent cancelIntent = new Intent(BuildTask.ACTION_CANCEL_BUILD).setPackage(activity.getPackageName());
            return PendingIntent.getBroadcast(activity, 0, cancelIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        }

        private void createNotificationChannelIfNeeded() {
            DesignActivity activity = getActivity();
            if (activity == null) return;

            CharSequence name = "Build Notifications";
            String description = "Notifications for build progress";
            int importance = NotificationManager.IMPORTANCE_LOW;
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, name, importance);
            channel.setDescription(description);
            notificationManager.createNotificationChannel(channel);
        }

        private void updateRunButton(boolean isRunning) {
            var context = getActivity();
            btnRun.setBackgroundTintList(ColorStateList.valueOf(ThemeUtils.getColor(context, isRunning ? R.attr.colorErrorContainer : R.attr.colorPrimary)));
            btnRun.setIcon(ContextCompat.getDrawable(context, isRunning ? R.drawable.ic_mtrl_stop : R.drawable.ic_mtrl_run));
            btnRun.setIconTint(ColorStateList.valueOf(ThemeUtils.getColor(context, isRunning ? R.attr.colorOnErrorContainer : R.attr.colorSurfaceContainerLowest)));
            btnRun.setTextColor(ColorStateList.valueOf(ThemeUtils.getColor(context, isRunning ? R.attr.colorOnErrorContainer : R.attr.colorSurfaceContainerLowest)));
            btnRun.setText(isRunning ? "Stop" : "Run");
            btnOptions.setEnabled(!isRunning);
            progressContainer.setVisibility(isRunning ? View.VISIBLE : View.GONE);
        }
    }

    private static class ProjectLoader extends BaseTask {
        private final Bundle savedInstanceState;
        private final ExecutorService executorService = Executors.newSingleThreadExecutor();

        public ProjectLoader(DesignActivity activity, Bundle savedInstanceState) {
            super(activity);
            this.savedInstanceState = savedInstanceState;
        }

        public void execute() {
            getActivity().k();
            executorService.execute(this::doInBackground);
        }

        private void doInBackground() {
            DesignActivity activity = getActivity();
            if (activity != null) {
                boolean shouldAskAboutRecovery = savedInstanceState == null
                        || savedInstanceState.getBoolean(STATE_WAITING_FOR_RECOVERY, false);
                activity.loadProject(!shouldAskAboutRecovery);
                activity.runOnUiThread(() -> {
                    activity.updateBottomMenu();
                    activity.refresh();
                    activity.h();
                    if (shouldAskAboutRecovery) {
                        activity.checkForUnsavedProjectData();
                    }
                });
            }
        }
    }

    private static class DiscardChangesProjectCloser extends BaseTask {
        private final ExecutorService executorService = Executors.newSingleThreadExecutor();

        public DiscardChangesProjectCloser(DesignActivity activity) {
            super(activity);
        }

        public void execute() {
            getActivity().k();
            executorService.execute(this::doInBackground);
        }

        private void doInBackground() {
            DesignActivity activity = getActivity();
            if (activity != null) {
                var sc_id = DesignActivity.sc_id;
                ProjectDataManagerRegistry.d(sc_id).v();
                ProjectDataManagerRegistry.d(sc_id).w();
                ProjectDataManagerRegistry.d(sc_id).u();
                activity.runOnUiThread(() -> {
                    activity.h();
                    activity.finish();
                });
            }
        }
    }

    private static class ProjectSaver extends BaseTask {
        private final ExecutorService executorService = Executors.newSingleThreadExecutor();

        public ProjectSaver(DesignActivity activity) {
            super(activity);
        }

        public void execute() {
            getActivity().k();
            executorService.execute(this::doInBackground);
        }

        private void doInBackground() {
            DesignActivity activity = getActivity();
            if (activity != null) {
                var sc_id = DesignActivity.sc_id;
                ProjectDataManagerRegistry.d(sc_id).a();
                ProjectDataManagerRegistry.b(sc_id).m();
                ProjectDataManagerRegistry.a(sc_id).j();
                ProjectDataManagerRegistry.d(sc_id).x();
                ProjectDataManagerRegistry.c(sc_id).l();
                activity.runOnUiThread(() -> {
                    ToastFactory.a(activity.getApplicationContext(), Helper.getResString(R.string.common_message_complete_save), ToastFactory.TOAST_NORMAL).show();
                    activity.saveVersionCodeInformationToProject();
                    activity.h();
                    ProjectDataManagerRegistry.d(sc_id).f();
                    ProjectDataManagerRegistry.d(sc_id).g();
                    ProjectDataManagerRegistry.d(sc_id).e();
                });
            }
        }
    }

    private static class SaveChangesProjectCloser extends BaseTask {
        private final ExecutorService executorService = Executors.newSingleThreadExecutor();

        public SaveChangesProjectCloser(DesignActivity activity) {
            super(activity);
        }

        public void execute() {
            getActivity().k();
            executorService.execute(this::doInBackground);
        }

        private void doInBackground() {
            DesignActivity activity = getActivity();
            if (activity != null) {
                var sc_id = DesignActivity.sc_id;
                ProjectDataManagerRegistry.d(sc_id).a();
                ProjectDataManagerRegistry.b(sc_id).m();
                ProjectDataManagerRegistry.a(sc_id).j();
                ProjectDataManagerRegistry.d(sc_id).x();
                ProjectDataManagerRegistry.c(sc_id).l();
                ProjectDataManagerRegistry.d(sc_id).h();
                activity.runOnUiThread(() -> {
                    ToastFactory.a(activity.getApplicationContext(), Helper.getResString(R.string.common_message_complete_save), ToastFactory.TOAST_NORMAL).show();
                    activity.saveVersionCodeInformationToProject();
                    activity.h();
                    activity.finish();
                });
            }
        }
    }

    private static class UnsavedChangesSaver extends BaseTask {
        private final ExecutorService executorService = Executors.newSingleThreadExecutor();

        public UnsavedChangesSaver(DesignActivity activity) {
            super(activity);
        }

        public void execute() {
            executorService.execute(this::doInBackground);
        }

        private void doInBackground() {
            DesignActivity activity = getActivity();
            if (activity != null) {
                ProjectDataManager ecInstance = ProjectDataManagerRegistry.a(sc_id);
                synchronized (ecInstance) {
                    ecInstance.k();
                }
            }
        }
    }

    private class ViewPagerAdapter extends FragmentPagerAdapter {
        private final String[] labels;

        public ViewPagerAdapter(FragmentManager fragmentManager) {
            super(fragmentManager);
            labels = new String[]{
                    Helper.getResString(R.string.design_tab_title_view),
                    Helper.getResString(R.string.design_tab_title_event),
                    Helper.getResString(R.string.design_tab_title_component),
                    Helper.getResString(R.string.design_tab_title_strings)};
        }

        @Override
        public int getCount() {
            return 4;
        }

        @Override
        public CharSequence getPageTitle(int position) {
            return labels[position];
        }

        @Override
        @NonNull
        public Object instantiateItem(@NonNull ViewGroup container, int position) {
            Fragment fragment = (Fragment) super.instantiateItem(container, position);
            if (position == 0) {
                viewTabAdapter = (ViewEditorFragment) fragment;
            } else if (position == 1) {
                eventTabAdapter = (LogicEventEditorFragment) fragment;
            } else if (position == 2) {
                componentTabAdapter = (LogicComponentListFragment) fragment;
            } else if (position == 3) {
                stringsTabAdapter = (StringsTabFragment) fragment;
            }

            return fragment;
        }

        @Override
        @NonNull
        public Fragment getItem(int position) {
            if (position == 0) {
                return new ViewEditorFragment();
            } else if (position == 1) {
                return new LogicEventEditorFragment();
            } else if (position == 2) {
                return new LogicComponentListFragment();
            } else {
                return new StringsTabFragment();
            }
        }
    }
}
