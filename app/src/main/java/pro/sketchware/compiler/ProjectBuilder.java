package pro.sketchware.compiler;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.StrictMode;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.util.Log;
import android.widget.Toast;

import com.android.sdklib.build.ApkBuilder;
import com.android.tools.r8.CompilationFailedException;
import com.android.tools.r8.CompilationMode;
import com.android.tools.r8.D8;
import com.android.tools.r8.D8Command;
import com.android.tools.r8.OutputMode;
import com.android.sdklib.build.ApkCreationException;
import com.android.sdklib.build.DuplicateFileException;
import com.android.sdklib.build.SealedApkException;
import com.github.megatronking.stringfog.plugin.StringFogClassInjector;
import com.github.megatronking.stringfog.plugin.StringFogMappingPrinter;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iyxan23.zipalignjava.InvalidZipException;
import com.iyxan23.zipalignjava.ZipAlign;

import org.xml.sax.SAXException;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import mod.agus.jcoderz.dex.Dex;
import mod.agus.jcoderz.dex.FieldId;
import mod.agus.jcoderz.dex.MethodId;
import mod.agus.jcoderz.dex.ProtoId;
import mod.agus.jcoderz.dx.command.dexer.DxContext;
import mod.agus.jcoderz.dx.command.dexer.Main;
import mod.agus.jcoderz.dx.merge.CollisionPolicy;
import mod.agus.jcoderz.dx.merge.DexMerger;
import mod.agus.jcoderz.editor.library.ExtLibSelected;
import mod.agus.jcoderz.editor.manage.library.locallibrary.ManageLocalLibrary;
import mod.hey.studios.build.BuildSettings;
import mod.hey.studios.compiler.kotlin.KotlinCompilerBridge;
import mod.hey.studios.project.ProjectSettings;
import mod.hey.studios.project.proguard.ProguardHandler;
import mod.hey.studios.util.SystemLogPrinter;
import mod.jbk.build.BuildProgressReceiver;
import mod.jbk.build.BuiltInLibraries;
import mod.jbk.build.compiler.dex.DexCompiler;
import mod.jbk.build.compiler.resource.ResourceCompiler;
import mod.jbk.util.JavaSourceCompatibilitySanitizer;
import mod.jbk.util.LogUtil;
import mod.jbk.util.TestkeySignBridge;
import mod.pranav.build.JarBuilder;
import mod.pranav.build.R8Compiler;
import mod.pranav.viewbinding.ViewBindingBuilder;
import pro.sketchware.SketchApplication;
import pro.sketchware.util.library.BuiltInLibraryManager;
import pro.sketchware.utility.FilePathUtil;
import pro.sketchware.utility.FileUtil;
import pro.sketchware.utility.SketchwareUtil;
import proguard.Configuration;
import proguard.ConfigurationParser;
import proguard.ParseException;
import proguard.ProGuard;

import pro.sketchware.beans.ProjectSettingsStore;
import pro.sketchware.filemanagers.FileCryptoUtils;
import pro.sketchware.filemanagers.ProjectResourceStore;
import pro.sketchware.workspace.ProjectArchiveManager;
import pro.sketchware.workspace.ProjectWorkspaceManager;

public class ProjectBuilder {
    public static final String TAG = "AppBuilder";

    private final File aapt2Binary;
    private final Context context;
    public BuildSettings build_settings;
    public ProjectWorkspaceManager workspace;
    public FilePathUtil fpu;
    public ManageLocalLibrary mll;
    public BuiltInLibraryManager builtInLibraryManager;
    public String androidJarPath;
    public ProguardHandler proguard;
    public ProjectSettings settings;
    private BuildProgressReceiver progressReceiver;
    private boolean buildAppBundle = false;
    private ArrayList<File> dexesToAddButNotMerge = new ArrayList<>();

    /**
     * Timestamp keeping track of when compiling the project's resources started, needed for stats of how long compiling took.
     */
    private long timestampResourceCompilationStarted;

    public ProjectBuilder(Context context, ProjectWorkspaceManager workspace) {
        /* Detect some bad behaviour of the app */
        // Global VM policy is an app-wide side effect; only enforce it in debug builds.
        boolean debuggable = false;
        try {
            debuggable = (context.getPackageManager().getApplicationInfo(context.getPackageName(), 0).flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        } catch (Exception ignored) {
        }
        if (debuggable) {
            StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder()
                    .detectAll()
                    .penaltyLog()
                    .build()
            );
        }

        SystemLogPrinter.start();

        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);

            LogUtil.d(TAG, "Running Sketchware IA " + info.versionName + " (" + info.versionCode + ")");

            ApplicationInfo applicationInfo = context.getPackageManager().getApplicationInfo(context.getPackageName(), 0);

            long fileSizeInBytes = new File(applicationInfo.sourceDir).length();
            LogUtil.d(TAG, "base.apk's size is " + Formatter.formatFileSize(context, fileSizeInBytes) + " (" + fileSizeInBytes + " B)");
        } catch (PackageManager.NameNotFoundException e) {
            LogUtil.e(TAG, "Somehow failed to get package info about us!", e);
        }

        // Packaged as a native library: the installer extracts it to a directory apps may execute


        // from, unlike files the app writes itself (blocked since targetSdk 29).


        aapt2Binary = new File(context.getApplicationInfo().nativeLibraryDir, "libaapt2.so");
        build_settings = new BuildSettings(workspace.sc_id);
        this.context = context;
        this.workspace = workspace;
        fpu = new FilePathUtil();
        mll = new ManageLocalLibrary(workspace.sc_id);
        builtInLibraryManager = new BuiltInLibraryManager(workspace.sc_id);
        File defaultAndroidJar = new File(BuiltInLibraries.EXTRACTED_COMPILE_ASSETS_PATH, "android.jar");
        androidJarPath = build_settings.getValue(BuildSettings.SETTING_ANDROID_JAR_PATH, defaultAndroidJar.getAbsolutePath());
        proguard = new ProguardHandler(workspace.sc_id);
        settings = new ProjectSettings(workspace.sc_id);
    }

    public ProjectBuilder(BuildProgressReceiver buildAsyncTask, Context context, ProjectWorkspaceManager workspace) {
        this(context, workspace);
        progressReceiver = buildAsyncTask;
    }

    /**
     * Checks if a file on local storage differs from a file in assets, and if so,
     * replaces the file on local storage with the one in assets.
     * <p/>
     * The files' sizes are compared, not content.
     *
     * @param fileInAssets The file in assets relative to assets/ in the APK
     * @param targetFile   The file on local storage
     * @return If the file in assets has been extracted
     */
    public static boolean hasFileChanged(String fileInAssets, String targetFile) {
        long length;
        File compareToFile = new File(targetFile);
        FileCryptoUtils fileUtil = new FileCryptoUtils();
        long lengthOfFileInAssets = fileUtil.a(SketchApplication.getContext(), fileInAssets);
        if (compareToFile.exists()) {
            length = compareToFile.length();
        } else {
            length = 0;
        }
        if (lengthOfFileInAssets == length) {
            return false;
        }

        /* Delete the file */
        fileUtil.a(compareToFile);
        /* Copy the file from assets to local storage */
        fileUtil.a(SketchApplication.getContext(), fileInAssets, targetFile);
        return true;
    }

    /**
     * Compile resources and log time needed.
     *
     * @throws Exception Thrown when anything goes wrong while compiling resources
     */
    public void compileResources() throws Exception {
        timestampResourceCompilationStarted = System.currentTimeMillis();
        ResourceCompiler compiler = new ResourceCompiler(
                this,
                aapt2Binary,
                buildAppBundle,
                progressReceiver);
        compiler.compile();
        LogUtil.d(TAG, "Compiling resources took " + (System.currentTimeMillis() - timestampResourceCompilationStarted) + " ms");
    }

    public void generateViewBinding() throws IOException, SAXException {
        if (!shouldGenerateViewBinding()) {
            return;
        }
        File outputDirectory = new File(workspace.javaFilesPath + File.separator + workspace.packageName.replace(".", File.separator) + File.separator + "databinding");
        outputDirectory.mkdirs();

        List<File> layouts = FileUtil.listFiles(workspace.layoutFilesPath, "xml").stream()
                .map(File::new)
                .collect(Collectors.toList());

        ViewBindingBuilder builder = new ViewBindingBuilder(layouts, outputDirectory, workspace.packageName);

        builder.generateBindings();
    }

    private boolean shouldGenerateViewBinding() {
        if (settings.getValue(ProjectSettings.SETTING_ENABLE_VIEWBINDING, ProjectSettings.SETTING_GENERIC_VALUE_FALSE)
                .equals(ProjectSettings.SETTING_GENERIC_VALUE_TRUE)) {
            return true;
        }
        return containsViewBindingReference(new File(workspace.javaFilesPath));
    }

    private boolean containsViewBindingReference(File file) {
        if (file == null || !file.exists()) {
            return false;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) {
                return false;
            }
            for (File child : children) {
                if (containsViewBindingReference(child)) {
                    return true;
                }
            }
            return false;
        }
        if (!file.getName().endsWith(".java") || file.length() > 1024 * 1024) {
            return false;
        }
        String content = FileUtil.readFile(file.getAbsolutePath());
        return content.contains(".databinding.");
    }

    public boolean isD8Enabled() {
        return build_settings.getValue(
                BuildSettings.SETTING_DEXER,
                BuildSettings.DEFAULT_DEXER
        ).equals(BuildSettings.SETTING_DEXER_D8);
    }

    public String getDxRunningText() {
        return (isD8Enabled() ? "D8" : "Dx") + " is running...";
    }

    /**
     * Compile Java classes into DEX file(s)
     *
     * @throws Exception Thrown if the compiler had any problems compiling
     */
    public void createDexFilesFromClasses() throws Exception {
        FileUtil.makeDir(workspace.binDirectoryPath + File.separator + "dex");
        if (proguard.isShrinkingEnabled() && proguard.isR8Enabled()) return;

        if (isD8Enabled()) {
            long savedTimeMillis = System.currentTimeMillis();
            try {
                DexCompiler.compileDexFiles(this);
                LogUtil.d(TAG, "D8 took " + (System.currentTimeMillis() - savedTimeMillis) + " ms");
            } catch (Exception e) {
                LogUtil.e(TAG, "D8 failed to process .class files", e);
                throw e;
            }
        } else {
            long savedTimeMillis = System.currentTimeMillis();
            List<String> args = Arrays.asList(
                    "--debug",
                    "--verbose",
                    "--multi-dex",
                    "--output=" + workspace.binDirectoryPath + File.separator + "dex",
                    proguard.isShrinkingEnabled() ? workspace.proguardClassesPath : workspace.compiledClassesPath
            );

            try {
                LogUtil.d(TAG, "Running Dx with these arguments: " + args);

                Main.clearInternTables();
                Main.Arguments arguments = new Main.Arguments();
                Method parseMethod = Main.Arguments.class.getDeclaredMethod("parse", String[].class);
                parseMethod.setAccessible(true);
                parseMethod.invoke(arguments, (Object) args.toArray(new String[0]));

                Main.run(arguments);
                LogUtil.d(TAG, "Dx took " + (System.currentTimeMillis() - savedTimeMillis) + " ms");
            } catch (Exception e) {
                LogUtil.e(TAG, "Dx failed to process .class files", e);
                throw e;
            }
        }
    }

    public String getClasspath() {
        StringBuilder classpath = new StringBuilder();

        /*
         * Add yq#u (.sketchware/mysc/xxx/bin/classes) if it exists
         * since there might be compiled Kotlin files for ecj to use classpath as.
         */
        KotlinCompilerBridge.maybeAddKotlinFilesToClasspath(classpath, workspace);

        /* Add android.jar */
        classpath.append(androidJarPath);

        /* Add HTTP legacy files if wanted */
        if (!build_settings.getValue(BuildSettings.SETTING_NO_HTTP_LEGACY,
                BuildSettings.SETTING_GENERIC_VALUE_FALSE).equals(BuildSettings.SETTING_GENERIC_VALUE_TRUE)) {
            classpath.append(":").append(BuiltInLibraries.getLibraryClassesJarPathString(BuiltInLibraries.HTTP_LEGACY_ANDROID));
        }

        /* Include MultiDex library if needed */
        if (settings.getMinSdkVersion() < 21) {
            classpath.append(":").append(BuiltInLibraries.getLibraryClassesJarPathString(BuiltInLibraries.ANDROIDX_MULTIDEX));
        }

        /*
         * Add lambda helper classes
         * Since all versions above java 7 supports lambdas, this should work
         */
        if (!build_settings.getValue(BuildSettings.SETTING_JAVA_VERSION,
                        BuildSettings.DEFAULT_JAVA_VERSION)
                .equals(BuildSettings.SETTING_JAVA_VERSION_1_7)) {
            classpath.append(":").append(new File(BuiltInLibraries.EXTRACTED_COMPILE_ASSETS_PATH, "core-lambda-stubs.jar").getAbsolutePath());
        }

        /* Add used built-in libraries to the classpath */
        for (ProjectLibraryInfo library : builtInLibraryManager.getLibraries()) {
            classpath.append(":").append(BuiltInLibraries.getLibraryClassesJarPathString(library.getName()));
        }

        /* Add local libraries to the classpath */
        classpath.append(mll.getJarLocalLibrary());

        /* Append user's custom classpath */
        if (!build_settings.getValue(BuildSettings.SETTING_CLASSPATH, "").isEmpty()) {
            classpath.append(":").append(build_settings.getValue(BuildSettings.SETTING_CLASSPATH, ""));
        }

        /* Add JARs from project's classpath */
        String path = FileUtil.getExternalStorageDir() + "/.sketchware/data/" + workspace.sc_id + "/files/classpath/";
        ArrayList<String> jars = FileUtil.listFiles(path, "jar");
        classpath.append(":").append(TextUtils.join(":", jars));

        return classpath.toString();
    }

    /**
     * @return Similar to {@link ProjectBuilder#getClasspath()}, but doesn't return some local libraries' JARs if ProGuard full mode is enabled
     */
    public String getProguardClasspath() {
        Collection<String> localLibraryJarsWithFullModeOn = new LinkedList<>();

        for (HashMap<String, Object> localLibrary : mll.list) {
            Object nameObject = localLibrary.get("name");
            Object jarPathObject = localLibrary.get("jarPath");

            if (nameObject instanceof String name && jarPathObject instanceof String jarPath) {

                if (localLibrary.containsKey("jarPath") && proguard.libIsProguardFMEnabled(name)) {
                    localLibraryJarsWithFullModeOn.add(jarPath);
                }
            }
        }

        String normalClasspath = getClasspath();
        StringBuilder classpath = new StringBuilder();
        normalClasspathLoop:
        for (String classpathPart : normalClasspath.split(":")) {
            for (String jarPathToExclude : localLibraryJarsWithFullModeOn) {
                if (classpathPart.equals(jarPathToExclude)) {
                    localLibraryJarsWithFullModeOn.remove(jarPathToExclude);
                    continue normalClasspathLoop;
                }
            }

            if (!classpathPart.equals(workspace.compiledClassesPath)) {
                classpath.append(classpathPart).append(':');
            }
        }

        // remove trailing delimiter


        classpath.deleteCharAt(classpath.length() - 1);

        return classpath.toString();
    }

    /**
     * Dexes libraries.
     *
     * @return List of result DEX files which were merged or couldn't be merged with others.
     * @throws Exception Thrown if merging had problems
     */
    private Collection<File> dexLibraries(File outputDirectory, List<File> dexes) throws Exception {
        int lastDexNumber = 1;
        String nextMergedDexFilename;
        Collection<File> resultDexFiles = new LinkedList<>();
        LinkedList<Dex> dexObjects = new LinkedList<>();
        Iterator<File> toMergeIterator = dexes.iterator();

        Set<FieldId> mergedDexFields;
        Set<MethodId> mergedDexMethods;
        Set<ProtoId> mergedDexProtos;
        Set<Integer> mergedDexTypes;

        {
            // Closable gets closed automatically


            Dex firstDex = new Dex(new FileInputStream(toMergeIterator.next()));
            dexObjects.add(firstDex);
            mergedDexFields = new HashSet<>(firstDex.fieldIds());
            mergedDexMethods = new HashSet<>(firstDex.methodIds());
            mergedDexProtos = new HashSet<>(firstDex.protoIds());
            mergedDexTypes = new HashSet<>(firstDex.typeIds());
        }

        while (toMergeIterator.hasNext()) {
            File dexFile = toMergeIterator.next();
            nextMergedDexFilename = lastDexNumber == 1 ? "classes.dex" : "classes" + lastDexNumber + ".dex";

            // Closable gets closed automatically


            Dex dex = new Dex(new FileInputStream(dexFile));

            boolean canMerge = true;
            Set<FieldId> newDexFieldIds = new HashSet<>();
            Set<MethodId> newDexMethodIds = new HashSet<>();
            Set<ProtoId> newDexProtoIds = new HashSet<>();
            Set<Integer> newDexTypeIds = new HashSet<>();

            bruh:
            {
                for (FieldId fieldId : dex.fieldIds()) {
                    if (mergedDexFields.contains(fieldId) || !newDexFieldIds.add(fieldId)) {
                        continue;
                    }

                    if (mergedDexFields.size() + newDexFieldIds.size() > 0xffff) {
                        LogUtil.d(TAG, "Can't merge DEX file to " + nextMergedDexFilename +
                                " because it has too many new field IDs. "
                                + nextMergedDexFilename + " will have " + mergedDexFields.size() + " field IDs");
                        canMerge = false;
                        break bruh;
                    }
                }

                for (MethodId methodId : dex.methodIds()) {
                    if (mergedDexMethods.contains(methodId) || !newDexMethodIds.add(methodId)) {
                        continue;
                    }

                    if (mergedDexMethods.size() + newDexMethodIds.size() > 0xffff) {
                        LogUtil.d(TAG, "Can't merge DEX file to " + nextMergedDexFilename +
                                " because it has too many new method IDs. "
                                + nextMergedDexFilename + " will have " + mergedDexMethods.size() + " method IDs");
                        canMerge = false;
                        break bruh;
                    }
                }

                for (ProtoId protoId : dex.protoIds()) {
                    if (mergedDexProtos.contains(protoId) || !newDexProtoIds.add(protoId)) {
                        continue;
                    }

                    if (mergedDexProtos.size() + newDexProtoIds.size() > 0xffff) {
                        LogUtil.d(TAG, "Can't merge DEX file to " + nextMergedDexFilename +
                                " because it has too many new proto IDs. "
                                + nextMergedDexFilename + " will have " + mergedDexProtos.size() + " proto IDs");
                        canMerge = false;
                        break bruh;
                    }
                }

                for (Integer typeId : dex.typeIds()) {
                    if (mergedDexTypes.contains(typeId) || !newDexTypeIds.add(typeId)) {
                        continue;
                    }

                    if (mergedDexTypes.size() + newDexTypeIds.size() > 0xffff) {
                        LogUtil.d(TAG, "Can't merge DEX file to " + nextMergedDexFilename +
                                " because it has too many new type IDs. "
                                + nextMergedDexFilename + " will have " + mergedDexTypes.size() + " type IDs");
                        canMerge = false;
                        break bruh;
                    }
                }
            }

            if (canMerge) {
                LogUtil.d(TAG, "Merging DEX #" + dexes.indexOf(dexFile) + " as well to " + nextMergedDexFilename);
                dexObjects.add(dex);
                mergedDexFields.addAll(newDexFieldIds);
                mergedDexMethods.addAll(newDexMethodIds);
                mergedDexProtos.addAll(newDexProtoIds);
                mergedDexTypes.addAll(newDexTypeIds);
            } else {
                File target = new File(outputDirectory, nextMergedDexFilename);
                mergeDexes(target, dexObjects);
                resultDexFiles.add(target);
                dexObjects.clear();
                dexObjects.add(dex);

                mergedDexFields = new HashSet<>(dex.fieldIds());
                mergedDexMethods = new HashSet<>(dex.methodIds());
                mergedDexProtos = new HashSet<>(dex.protoIds());
                mergedDexTypes = new HashSet<>(dex.typeIds());
                lastDexNumber++;
            }
        }
        if (!dexObjects.isEmpty()) {
            File file = new File(outputDirectory, lastDexNumber == 1 ? "classes.dex" : "classes" + lastDexNumber + ".dex");
            mergeDexes(file, dexObjects);
            resultDexFiles.add(file);
        }

        return resultDexFiles;
    }

    /**
     * Get package names of in-use libraries which have resources, separated by <code>:</code>.
     */
    public String getLibraryPackageNames() {
        StringBuilder extraPackages = new StringBuilder();
        for (ProjectLibraryInfo library : builtInLibraryManager.getLibraries()) {
            if (library.hasResources()) {
                extraPackages.append(library.getPackageName()).append(":");
            }
        }
        return extraPackages + mll.getPackageNameLocalLibrary();
    }

    /**
     * Run Eclipse Compiler to compile Java files.
     */
    public void compileJavaCode() throws ProjectResourceStore, IOException {
        long savedTimeMillis = System.currentTimeMillis();
        sanitizeJavaSourcesBeforeCompile();

        class EclipseOutOutputStream extends OutputStream {

            private final StringBuffer mBuffer = new StringBuffer();

            @Override
            public void write(int b) {
                mBuffer.append((char) b);
            }

            public String getOut() {
                return mBuffer.toString();
            }
        }

        class EclipseErrOutputStream extends OutputStream {

            private final StringBuffer mBuffer = new StringBuffer();

            @Override
            public void write(int b) {
                mBuffer.append((char) b);
            }

            public String getOut() {
                return mBuffer.toString();
            }
        }

        try (EclipseOutOutputStream outOutputStream = new EclipseOutOutputStream();
             PrintWriter outWriter = new PrintWriter(outOutputStream);
             EclipseErrOutputStream errOutputStream = new EclipseErrOutputStream();
             PrintWriter errWriter = new PrintWriter(errOutputStream)) {

            ArrayList<String> args = new ArrayList<>();
            args.add("-" + build_settings.getValue(BuildSettings.SETTING_JAVA_VERSION,
                    BuildSettings.DEFAULT_JAVA_VERSION));
            args.add("-nowarn");
            if (!build_settings.getValue(BuildSettings.SETTING_NO_WARNINGS,
                    BuildSettings.SETTING_GENERIC_VALUE_TRUE).equals(BuildSettings.SETTING_GENERIC_VALUE_TRUE)) {
                args.add("-deprecation");
            }
            args.add("-d");
            args.add(workspace.compiledClassesPath);
            args.add("-cp");
            args.add(getClasspath());
            args.add("-proc:none");
            args.add(workspace.javaFilesPath);
            args.add(workspace.rJavaDirectoryPath);
            String pathJava = fpu.getPathJava(workspace.sc_id);
            if (FileUtil.isExistFile(pathJava)) {
                args.add(pathJava);
            }
            String pathBroadcast = fpu.getPathBroadcast(workspace.sc_id);
            if (FileUtil.isExistFile(pathBroadcast)) {
                args.add(pathBroadcast);
            }
            String pathService = fpu.getPathService(workspace.sc_id);
            if (FileUtil.isExistFile(pathService)) {
                args.add(pathService);
            }

            /* Avoid "package ;" line in that file causing issues while compiling */
            File rJavaFileWithoutPackage = new File(workspace.rJavaDirectoryPath, "R.java");
            if (rJavaFileWithoutPackage.exists() && !rJavaFileWithoutPackage.delete()) {
                LogUtil.w(TAG, "Failed to delete file " + rJavaFileWithoutPackage.getAbsolutePath());
            }

            /* Start compiling */
            org.eclipse.jdt.internal.compiler.batch.Main main = new org.eclipse.jdt.internal.compiler.batch.Main(outWriter, errWriter, false, null, null);
            LogUtil.d(TAG, "Running Eclipse compiler with these arguments: " + args);
            main.compile(args.toArray(new String[0]));

            LogUtil.d(TAG, "System.out of Eclipse compiler: " + outOutputStream.getOut());
            if (main.globalErrorsCount <= 0) {
                LogUtil.d(TAG, "System.err of Eclipse compiler: " + errOutputStream.getOut());
                LogUtil.d(TAG, "Compiling Java files took " + (System.currentTimeMillis() - savedTimeMillis) + " ms");
            } else {
                LogUtil.e(TAG, "Failed to compile Java files");
                throw new ProjectResourceStore(errOutputStream.getOut());
            }
        }
    }

    private void sanitizeJavaSourcesBeforeCompile() {
        JavaSourceCompatibilitySanitizer.sanitizeDirectory(new File(workspace.javaFilesPath));
        JavaSourceCompatibilitySanitizer.sanitizeDirectory(new File(fpu.getPathJava(workspace.sc_id)));
        JavaSourceCompatibilitySanitizer.sanitizeDirectory(new File(fpu.getPathBroadcast(workspace.sc_id)));
        JavaSourceCompatibilitySanitizer.sanitizeDirectory(new File(fpu.getPathService(workspace.sc_id)));
    }

    public void buildApk() throws ProjectSettingsStore {
        String firstDexPath = dexesToAddButNotMerge.isEmpty() ? workspace.classesDexPath : dexesToAddButNotMerge.remove(0).getAbsolutePath();
        try {
            ApkBuilder apkBuilder = new ApkBuilder(new File(workspace.unsignedUnalignedApkPath), new File(workspace.resourcesApkPath), new File(firstDexPath), null, null, System.out);

            for (ProjectLibraryInfo library : builtInLibraryManager.getLibraries()) {
                apkBuilder.addResourcesFromJar(BuiltInLibraries.getLibraryClassesJarPath(library.getName()));
            }

            for (String jarPath : mll.getJarLocalLibrary().split(":")) {
                if (!jarPath.trim().isEmpty()) {
                    apkBuilder.addResourcesFromJar(new File(jarPath));
                }
            }

            /* Add project's native libraries */
            File nativeLibrariesDirectory = new File(fpu.getPathNativelibs(workspace.sc_id));
            if (nativeLibrariesDirectory.exists()) {
                apkBuilder.addNativeLibraries(nativeLibrariesDirectory);
            }

            /* Add Local libraries' native libraries */
            for (String nativeLibraryDirectory : mll.getNativeLibs()) {
                apkBuilder.addNativeLibraries(new File(nativeLibraryDirectory));
            }

            /* Add built-in libraries' native libraries, e.g. Unity Ads' coherencelib */
            for (ProjectLibraryInfo library : builtInLibraryManager.getLibraries()) {
                File jni = new File(BuiltInLibraries.getLibraryPath(library.getName()), "jni");
                if (jni.isDirectory()) {
                    apkBuilder.addNativeLibraries(jni);
                }
            }

            if (dexesToAddButNotMerge.isEmpty()) {
                List<String> dexFiles = FileUtil.listFiles(workspace.binDirectoryPath, "dex");
                for (String dexFile : dexFiles) {
                    if (!Uri.fromFile(new File(dexFile)).getLastPathSegment().equals("classes.dex")) {
                        apkBuilder.addFile(new File(dexFile), Uri.parse(dexFile).getLastPathSegment());
                    }
                }
            } else {
                int dexNumber = 2;

                for (File dexFile : dexesToAddButNotMerge) {
                    apkBuilder.addFile(dexFile, "classes" + dexNumber + ".dex");
                    dexNumber++;
                }
            }

            apkBuilder.setDebugMode(false);
            apkBuilder.sealApk();
        } catch (ApkCreationException | SealedApkException e) {
            throw new ProjectSettingsStore(e.getMessage());
        } catch (DuplicateFileException e) {
            String message = "Duplicate files from two libraries detected \r\n";
            message += "File1: " + e.getFile1() + " \r\n";
            message += "File2: " + e.getFile2() + " \r\n";
            message += "Archive path: " + e.getArchivePath();
            throw new ProjectSettingsStore(message);
        }
        LogUtil.d(TAG, "Time passed since starting to compile resources until building the unsigned APK: " +
                (System.currentTimeMillis() - timestampResourceCompilationStarted) + " ms");
    }

    /**
     * Either merges DEX files to as few as possible, or adds list of DEX files to add to the APK to
     * {@link #dexesToAddButNotMerge}.
     * <p>
     * Will merge DEX files if either the project's minSdkVersion is lower than 21, or if {@link jq#isDebugBuild}
     * of {@link yq#N} in {@link #workspace} is false.
     *
     * @throws Exception Thrown if merging failed
     */
    /**
     * The DEX files of a local library that only has its classes.jar, e.g. because converting it failed when it
     * was downloaded. Converted again on each change of the jar; when that fails too, the build stops with the
     * reason instead of producing an APK that declares the library's classes without containing them.
     */
    private List<File> dexLocalLibraryJar(String name, File jar) throws ProjectSettingsStore {
        if (!jar.isFile()) {
            throw new ProjectSettingsStore("Local library " + name + " has neither classes.dex nor classes.jar. Download it again.");
        }
        File output = new File(workspace.binDirectoryPath, "local_library_dex" + File.separator + name);
        File[] existing = output.listFiles((dir, file) -> file.endsWith(".dex"));
        boolean upToDate = existing != null && existing.length > 0
                && new File(output, "classes.dex").lastModified() >= jar.lastModified();
        if (!upToDate) {
            FileUtil.deleteFile(output.getAbsolutePath());
            if (!output.mkdirs()) throw new ProjectSettingsStore("Couldn't create " + output);
            List<Path> classpath = new ArrayList<>();
            for (String entry : getClasspath().split(":")) {
                File file = new File(entry);
                if (!entry.isEmpty() && !file.equals(jar) && !entry.equals(androidJarPath) && file.isFile()) {
                    classpath.add(file.toPath());
                }
            }
            try {
                D8.run(D8Command.builder()
                        .setMode(CompilationMode.RELEASE)
                        .setIntermediate(true)
                        .setMinApiLevel(settings.getMinSdkVersion())
                        .addLibraryFiles(new File(androidJarPath).toPath())
                        .addClasspathFiles(classpath)
                        .addProgramFiles(jar.toPath())
                        .setOutput(output.toPath(), OutputMode.DexIndexed)
                        .build());
            } catch (CompilationFailedException e) {
                FileUtil.deleteFile(output.getAbsolutePath());
                Throwable cause = e.getCause() != null ? e.getCause() : e;
                throw new ProjectSettingsStore("Local library " + name + " has no classes.dex and its classes.jar couldn't be converted: "
                        + cause.getMessage());
            }
        }
        File[] dexes = output.listFiles((dir, file) -> file.endsWith(".dex"));
        if (dexes == null || dexes.length == 0) {
            throw new ProjectSettingsStore("Converting local library " + name + " gave no DEX file.");
        }
        Arrays.sort(dexes);
        LogUtil.d(TAG, "Local library " + name + " converted from its classes.jar: " + Arrays.toString(dexes));
        return Arrays.asList(dexes);
    }

    public void getDexFilesReady() throws Exception {
        long savedTimeMillis = System.currentTimeMillis();
        ArrayList<File> dexes = new ArrayList<>();

        /* Add AndroidX MultiDex library if needed */
        if (settings.getMinSdkVersion() < 21) {
            dexes.add(BuiltInLibraries.getLibraryDexFile(BuiltInLibraries.ANDROIDX_MULTIDEX));
        }

        /* Add HTTP legacy files if wanted */
        if (!build_settings.getValue(BuildSettings.SETTING_NO_HTTP_LEGACY, ProjectSettings.SETTING_GENERIC_VALUE_FALSE)
                .equals(ProjectSettings.SETTING_GENERIC_VALUE_TRUE)) {
            dexes.add(BuiltInLibraries.getLibraryDexFile(BuiltInLibraries.HTTP_LEGACY_ANDROID));
        }

        /* Add used built-in libraries' DEX files; libraries with only resources have none */
        for (ProjectLibraryInfo builtInLibrary : builtInLibraryManager.getLibraries()) {
            File dexFile = BuiltInLibraries.getLibraryDexFile(builtInLibrary.getName());
            if (dexFile.exists()) {
                dexes.add(dexFile);
            }
        }

        /* Add local libraries' main DEX files */
        ArrayList<HashMap<String, Object>> list = mll.list;
        for (int i1 = 0, listSize = list.size(); i1 < listSize; i1++) {
            HashMap<String, Object> localLibrary = list.get(i1);
            Object localLibraryName = localLibrary.get("name");

            if (localLibraryName instanceof String) {
                Object localLibraryDexPath = localLibrary.get("dexPath");

                if (localLibraryDexPath instanceof String) {
                    if (!proguard.libIsProguardFMEnabled((String) localLibraryName)) {
                        dexes.add(new File((String) localLibraryDexPath));
                        /* Add library's extra DEX files */
                        File localLibraryDirectory = new File((String) localLibraryDexPath).getParentFile();

                        if (localLibraryDirectory != null) {
                            File[] localLibraryFiles = localLibraryDirectory.listFiles();

                            if (localLibraryFiles != null) {
                                for (File localLibraryFile : localLibraryFiles) {
                                    String filename = localLibraryFile.getName();

                                    if (!filename.equals("classes.dex")
                                            && filename.startsWith("classes") && filename.endsWith(".dex")) {
                                        dexes.add(localLibraryFile);
                                    }
                                }
                            }
                        }
                    }
                } else if (localLibrary.get("jarPath") instanceof String localLibraryJarPath) {
                    // Its manifest is merged like any other library's, so its code must be in the APK too,


                    // or an initializer or component it declares crashes the app at launch.


                    if (!proguard.libIsProguardFMEnabled((String) localLibraryName)) {
                        dexes.addAll(dexLocalLibraryJar((String) localLibraryName, new File(localLibraryJarPath)));
                    }
                } else {
                    SketchwareUtil.toastError("Invalid DEX file path of enabled Local library #" + i1, Toast.LENGTH_LONG);
                }
            } else {
                SketchwareUtil.toastError("Invalid name of enabled Local library #" + i1, Toast.LENGTH_LONG);
            }
        }

        for (String file : FileUtil.listFiles(workspace.binDirectoryPath + File.separator + "dex", "dex")) {
            dexes.add(new File(file));
        }

        LogUtil.d(TAG, "Will merge these " + dexes.size() + " DEX files to classes.dex: " + dexes);

        if (settings.getMinSdkVersion() < 21 || !workspace.N.isDebugBuild) {
            dexLibraries(new File(workspace.binDirectoryPath), dexes);
            LogUtil.d(TAG, "Merging DEX files took " + (System.currentTimeMillis() - savedTimeMillis) + " ms");
        } else {
            dexesToAddButNotMerge = dexes;
            LogUtil.d(TAG, "Skipped merging DEX files due to debug build with minSdkVersion >= 21");
        }
    }

    /**
     * Checks that the AAPT2 binary for this device's ABI got installed with the app.
     *
     * @throws By If it's missing or not executable
     */
    public void maybeExtractAapt2() throws ProjectSettingsStore {
        if (!aapt2Binary.isFile() || !aapt2Binary.canExecute()) {
            LogUtil.e(TAG, "AAPT2 isn't available at " + aapt2Binary);
            throw new ProjectSettingsStore("Looks like the device's architecture (" + Build.SUPPORTED_ABIS[0] + ") isn't supported: "
                    + aapt2Binary + " is missing or not executable.");
        }
    }

    /**
     * Checks if we need to extract any library/dependency from assets to filesDir,
     * and extracts them, if needed. Also initializes used built-in libraries.
     */
    public void buildBuiltInLibraryInformation() {
        if (workspace.N.g) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.ANDROIDX_APPCOMPAT);
            builtInLibraryManager.addLibrary(BuiltInLibraries.ANDROIDX_COORDINATORLAYOUT);
            builtInLibraryManager.addLibrary(BuiltInLibraries.MATERIAL);
        }
        if (workspace.N.isFirebaseEnabled) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.FIREBASE_COMMON);
        }
        if (workspace.N.isFirebaseAuthUsed) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.FIREBASE_AUTH);
        }
        if (workspace.N.isFirebaseDatabaseUsed) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.FIREBASE_DATABASE);
        }
        if (workspace.N.isFirebaseStorageUsed) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.FIREBASE_STORAGE);
        }
        if (workspace.N.isMapUsed) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.PLAY_SERVICES_MAPS);
        }
        if (workspace.N.isAdMobEnabled) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.PLAY_SERVICES_ADS);
        }
        if (workspace.N.isFusedLocationManagerUsed) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.PLAY_SERVICES_LOCATION);
        }
        if (workspace.N.isGsonUsed) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.GSON);
        }
        if (workspace.N.isGlideUsed) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.GLIDE);
        }
        if (workspace.N.isHttp3Used || workspace.N.isSupabaseUsed) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.OKHTTP_ANDROID);
        }
        if (workspace.N.isWorkManagerUsed) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.ANDROIDX_WORK_RUNTIME);
        }
        if (workspace.N.isBiometricManagerUsed) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.ANDROIDX_BIOMETRIC);
        }
        if (workspace.N.isUnityAdsUsed) {
            builtInLibraryManager.addLibrary(BuiltInLibraries.UNITY_ADS);
        }

        KotlinCompilerBridge.maybeAddKotlinBuiltInLibraryDependenciesIfPossible(this, builtInLibraryManager);

        ExtLibSelected.addUsedDependencies(workspace.N.x, builtInLibraryManager);
    }

    public BuiltInLibraryManager getBuiltInLibraryManager() {
        return builtInLibraryManager;
    }

    /**
     * Sign the debug APK file with testkey.
     * <p>
     * This method uses apksigner, but kellinwood's zipsigner as fallback.
     */
    public void signDebugApk() throws GeneralSecurityException, IOException, ClassNotFoundException, IllegalAccessException, InstantiationException {
        TestkeySignBridge.signWithTestkey(workspace.unsignedUnalignedApkPath, workspace.finalToInstallApkPath);
    }

    private void mergeDexes(File target, List<Dex> dexes) throws IOException {
        DexMerger merger = new DexMerger(dexes.toArray(new Dex[0]), CollisionPolicy.KEEP_FIRST, new DxContext());
        merger.merge().writeTo(target);
    }

    /**
     * Adds all built-in libraries' ProGuard rules to {@code args}, if any.
     *
     * @param args List of arguments to add built-in libraries' ProGuard roles to.
     */
    private void proguardAddLibConfigs(List<String> args) {
        for (ProjectLibraryInfo library : builtInLibraryManager.getLibraries()) {
            File config = BuiltInLibraries.getLibraryProguardConfiguration(library.getName());
            if (config.exists()) {
                args.add("-include");
                args.add(config.getAbsolutePath());
            }
        }
    }

    /**
     * Generates default ProGuard R.java rules and adds them to {@code args}.
     *
     * @param args List of arguments to add R.java rules to.
     */
    private void proguardAddRjavaRules(List<String> args) {
        FileUtil.writeFile(workspace.proguardAutoGeneratedExclusions, getRJavaRules());
        args.add("-include");
        args.add(workspace.proguardAutoGeneratedExclusions);
    }

    /**
     * Rules from androidx.startup's own consumer rules: initializers are only named in the manifest
     * ({@code <meta-data android:value="androidx.startup">}), so shrinking would remove them and the app would
     * crash at launch with a ClassNotFoundException from InitializationProvider.
     */
    private static final String ANDROIDX_STARTUP_RULES = """
            # androidx.startup initializers are created from their names in the manifest
            -keepnames class * extends androidx.startup.Initializer
            -keep class * extends androidx.startup.Initializer {
                <init>();
            }
            """;

    private String getRJavaRules() {
        StringBuilder sb = new StringBuilder("# R.java rules");
        for (ProjectLibraryInfo jp : builtInLibraryManager.getLibraries()) {
            if (jp.hasResources() && !jp.getPackageName().isEmpty()) {
                sb.append("\n");
                sb.append("-keep class ");
                sb.append(jp.getPackageName());
                sb.append(".** { *; }");
            }
        }
        for (HashMap<String, Object> hashMap : mll.list) {
            String obj = hashMap.get("name").toString();
            if (hashMap.containsKey("packageName") && !proguard.libIsProguardFMEnabled(obj)) {
                sb.append("\n");
                sb.append("-keep class ");
                sb.append(hashMap.get("packageName").toString());
                sb.append(".** { *; }");
            }
        }
        sb.append("\n");
        sb.append("-keep class ").append(workspace.packageName).append(".R { *; }").append('\n');
        sb.append(ANDROIDX_STARTUP_RULES);
        appendFullModeKeepRules(sb);
        return sb.toString();
    }

    private static final Pattern LIBRARY_VERSION_PATTERN = Pattern.compile("-(?:v)?\\d+\\..*$");

    /** Matches a local library to the built-in it replaces even when version names differ. */
    private static String libraryBaseName(String name) {
        Matcher matcher = LIBRARY_VERSION_PATTERN.matcher(name);
        return matcher.find() ? name.substring(0, matcher.start()) : name;
    }

    private static boolean matchesExcludedPackage(String className, Set<String> excludedPackages) {
        for (String pkg : excludedPackages) {
            if (className.startsWith(pkg + ".")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Full Mode libraries replacing an excluded built-in are the only copy of those classes, so
     * they are kept intact. Other Full Mode libraries remain free to shrink.
     */
    private void appendFullModeKeepRules(StringBuilder rules) {
        LinkedHashSet<String> excludedPackages = new LinkedHashSet<>();
        LinkedHashSet<String> excludedNames = new LinkedHashSet<>();
        String configPath = FileUtil.getExternalStorageDir() + "/.sketchware/data/"
                + workspace.sc_id + "/excluded_library";
        if (FileUtil.isExistFile(configPath)) {
            try {
                JsonObject config = JsonParser.parseString(FileUtil.readFile(configPath)).getAsJsonObject();
                if (config.has("first") && config.get("first").getAsBoolean() && config.has("second")) {
                    for (JsonElement element : config.getAsJsonArray("second")) {
                        String name = element.getAsString();
                        excludedNames.add(libraryBaseName(name));
                        for (BuiltInLibraries.BuiltInLibrary library : BuiltInLibraries.KNOWN_BUILT_IN_LIBRARIES) {
                            if (library.getName().equals(name)) {
                                library.getPackageName().ifPresent(pkg -> {
                                    if (!pkg.isEmpty()) excludedPackages.add(pkg);
                                });
                                break;
                            }
                        }
                    }
                }
            } catch (RuntimeException e) {
                LogUtil.e(TAG, "Could not read excluded built-in libraries", e);
            }
        }

        if (excludedPackages.isEmpty() && excludedNames.isEmpty()) return;

        LinkedHashSet<String> kept = new LinkedHashSet<>();
        for (HashMap<String, Object> library : mll.list) {
            Object name = library.get("name");
            if (name == null || !proguard.libIsProguardFMEnabled(name.toString())) continue;
            boolean replacesBuiltIn = excludedNames.contains(libraryBaseName(name.toString()));
            Object packageName = library.get("packageName");
            if (packageName instanceof String pkg && !pkg.isEmpty()) {
                if (replacesBuiltIn || excludedPackages.contains(pkg)) kept.add(pkg + ".**");
                continue;
            }
            Object jarPath = library.get("jarPath");
            if (!(jarPath instanceof String path)) continue;
            ArrayList<String> jarClasses = new ArrayList<>();
            boolean replacesExcluded = false;
            try (ZipFile jar = new ZipFile(path)) {
                Enumeration<? extends ZipEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    String entry = entries.nextElement().getName();
                    if (entry.endsWith(".class")) {
                        String className = entry.substring(0, entry.length() - 6).replace('/', '.');
                        jarClasses.add(className);
                        if (!replacesExcluded && matchesExcludedPackage(className, excludedPackages)) {
                            replacesExcluded = true;
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                LogUtil.e(TAG, "Could not scan " + path + " for Full Mode classes", e);
            }
            if (replacesBuiltIn || replacesExcluded) {
                kept.addAll(jarClasses);
            }
        }

        LogUtil.d(TAG, "Full Mode: keeping " + kept.size() + " excluded built-in class(es)");
        for (String className : kept) {
            rules.append("-keep class ").append(className).append(" { *; }\n");
        }
    }

    public void runR8() throws IOException {
        long savedTimeMillis = System.currentTimeMillis();

        ArrayList<String> config = new ArrayList<>();
        config.add(ProguardHandler.ANDROID_PROGUARD_RULES_PATH);
        config.add(workspace.proguardAaptRules);
        config.add(proguard.getCustomProguardRules());
        var rules = new ArrayList<>(Arrays.asList(getRJavaRules().split("\n")));
        for (ProjectLibraryInfo library : builtInLibraryManager.getLibraries()) {
            File f = BuiltInLibraries.getLibraryProguardConfiguration(library.getName());
            if (f.exists()) {
                config.add(f.getAbsolutePath());
            }
        }
        config.addAll(mll.getPgRules());
        ArrayList<String> jars = new ArrayList<>();
        jars.add(workspace.compiledClassesPath + ".jar");

        for (HashMap<String, Object> hashMap : mll.list) {
            String obj = hashMap.get("name").toString();
            if (hashMap.containsKey("jarPath") && proguard.libIsProguardFMEnabled(obj)) {
                jars.add(hashMap.get("jarPath").toString());
            }
        }
        try {
            JarBuilder.INSTANCE.generateJar(new File(workspace.compiledClassesPath));
            new R8Compiler(rules, config.toArray(new String[0]), getProguardClasspath().split(":"), jars.toArray(new String[0]), settings.getMinSdkVersion(), workspace).compile();
        } catch (Exception e) {
            throw new IOException(e);
        }
        LogUtil.d(TAG, "R8 took " + (System.currentTimeMillis() - savedTimeMillis) + " ms");
    }

    public void runProguard() throws IOException {
        long savedTimeMillis = System.currentTimeMillis();

        ArrayList<String> args = new ArrayList<>();

        /* Include global ProGuard rules */
        args.add("-include");
        args.add(ProguardHandler.ANDROID_PROGUARD_RULES_PATH);

        /* Include ProGuard rules generated by AAPT2 */
        args.add("-include");
        args.add(workspace.proguardAaptRules);

        /* Include custom ProGuard rules */
        args.add("-include");
        args.add(proguard.getCustomProguardRules());

        proguardAddLibConfigs(args);
        proguardAddRjavaRules(args);

        /* Include local libraries' ProGuard rules */
        for (String rule : mll.getPgRules()) {
            args.add("-include");
            args.add(rule);
        }

        /* Include compiled Java classes (?) IT SAYS -in*jar*s, so why include .class es? */
        args.add("-injars");
        args.add(workspace.compiledClassesPath);

        for (HashMap<String, Object> hashMap : mll.list) {
            String obj = hashMap.get("name").toString();
            if (hashMap.containsKey("jarPath") && proguard.libIsProguardFMEnabled(obj)) {
                args.add("-injars");
                args.add(hashMap.get("jarPath").toString());
            }
        }
        args.add("-libraryjars");
        args.add(getProguardClasspath());
        args.add("-outjars");
        args.add(workspace.proguardClassesPath);
        if (proguard.isDebugFilesEnabled()) {
            args.add("-printseeds");
            args.add(workspace.proguardSeedsPath);
            args.add("-printusage");
            args.add(workspace.proguardUsagePath);
            args.add("-printmapping");
            args.add(workspace.proguardMappingPath);
        }
        LogUtil.d(TAG, "About to run ProGuard with these arguments: " + args);

        Configuration configuration = new Configuration();

        try {
            ConfigurationParser parser = new ConfigurationParser(args.toArray(new String[0]), System.getProperties());
            try {
                parser.parse(configuration);
            } finally {
                parser.close();
            }
        } catch (ParseException e) {
            throw new IOException(e);
        }

        try {
            new ProGuard(configuration).execute();
        } catch (Exception e) {
            throw new IOException(e);
        }

        LogUtil.d(TAG, "ProGuard took " + (System.currentTimeMillis() - savedTimeMillis) + " ms");
    }

    public void runStringfog() {
        try {
            StringFogMappingPrinter stringFogMappingPrinter = new StringFogMappingPrinter(new File(workspace.binDirectoryPath,
                    "stringFogMapping.txt"));
            StringFogClassInjector stringFogClassInjector = new StringFogClassInjector(new String[0],
                    "UTF-8",
                    "com.github.megatronking.stringfog.xor.StringFogImpl",
                    "com.github.megatronking.stringfog.xor.StringFogImpl",
                    stringFogMappingPrinter);
            stringFogMappingPrinter.startMappingOutput();
            stringFogMappingPrinter.ouputInfo("UTF-8", "com.github.megatronking.stringfog.xor.StringFogImpl");
            stringFogClassInjector.doFog2ClassInDir(new File(workspace.compiledClassesPath));
            ProjectArchiveManager.a(context, "stringfog/stringfog.zip", workspace.compiledClassesPath);
        } catch (Exception e) {
            LogUtil.e("StringFog", "Failed to run StringFog", e);
        }
    }

    public void runZipalign(String inPath, String outPath) throws ProjectSettingsStore {
        LogUtil.d(TAG, "About to zipalign " + inPath + " to " + outPath);
        long savedTimeMillis = System.currentTimeMillis();

        try (RandomAccessFile in = new RandomAccessFile(inPath, "r");
             FileOutputStream out = new FileOutputStream(outPath)) {
            ZipAlign.alignZip(in, out);
        } catch (IOException e) {
            throw new ProjectSettingsStore("Couldn't run zipalign on " + inPath + " with output path " + outPath + ": " + Log.getStackTraceString(e));
        } catch (InvalidZipException e) {
            throw new ProjectSettingsStore("Failed to zipalign due to the given zip being invalid: " + Log.getStackTraceString(e));
        }

        LogUtil.d(TAG, "zipalign took " + (System.currentTimeMillis() - savedTimeMillis) + " ms");
    }

    public void setBuildAppBundle(boolean buildAppBundle) {
        this.buildAppBundle = buildAppBundle;
    }
}
