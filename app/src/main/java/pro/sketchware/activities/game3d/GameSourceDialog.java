package pro.sketchware.activities.game3d;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.IOException;
import java.util.List;

import mod.hey.studios.code.SrcCodeEditor;
import pro.sketchware.R;
import pro.sketchware.databinding.CodeEditorHsAsdBinding;

/** Native text editor; the owning project is responsible for validating and storing a change. */
public final class GameSourceDialog {
    public record Target(String id, String name) {
        public Target(int id, String name) { this(Integer.toString(id), name); }
    }
    public record Event(String id, String title) {}
    public interface Events {
        String load(String event);
        void apply(String event, String source) throws IOException;
    }

    private GameSourceDialog() {}

    static void showManager(Activity activity, String scene, List<Event> events,
                            List<Target> targets, Events owner) {
        showManager(activity, scene, events, targets, owner, R.string.game_3d_source_help);
    }

    public static void showManager(Activity activity, String scene, List<Event> events,
                                   List<Target> targets, Events owner, int helpText) {
        String[] options = events.stream().map(Event::title).toArray(String[]::new);
        new MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.game_3d_source_scene_title, scene))
                .setItems(options, (menu, which) -> {
                    try {
                        edit(activity, scene, events.get(which), targets, owner, helpText);
                    } catch (RuntimeException failure) {
                        Log.e("GameSourceDialog", "Unable to open the native game source editor", failure);
                        showError(activity, activity.getString(R.string.game_3d_source_open_error));
                    }
                })
                .setNegativeButton(R.string.common_word_cancel, null)
                .show();
    }

    static void showBlock(Activity activity, String original, List<Target> targets,
                          java.util.function.Consumer<String> apply) {
        try {
            edit(activity, activity.getString(R.string.game_3d_source_block_subtitle),
                    new Event("block", "Add Source"), targets, new Events() {
                        @Override public String load(String event) { return original; }
                        @Override public void apply(String event, String code) { apply.accept(code); }
                    }, R.string.game_3d_source_block_help);
        } catch (RuntimeException failure) {
            Log.e("GameSourceDialog", "Unable to open the native Add Source editor", failure);
            showError(activity, activity.getString(R.string.game_3d_source_open_error));
        }
    }

    private static void edit(Activity activity, String scene, Event event,
                             List<Target> targets, Events owner, int helpText) {
        String original = owner.load(event.id());
        // GodotActivity is not AppCompatActivity. Its raw Android inflater cannot resolve
        // Sora's nested AppCompat/Material button styles. Inflate with the dialog's delegate.
        var dialog = new AppCompatDialog(activity, R.style.Theme_SketchwarePro_SmallToolbar);
        dialog.supportRequestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.getDelegate().installViewFactory();
        var binding = CodeEditorHsAsdBinding.inflate(LayoutInflater.from(dialog.getContext()));
        var editor = binding.editor;
        editor.setText(original);
        SrcCodeEditor.loadCESettings(activity, editor, "game3d_source", true);
        binding.toolbar.setTitle(event.title());
        binding.toolbar.setSubtitle(scene);
        binding.toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material);
        binding.toolbar.setNavigationContentDescription(R.string.abc_action_bar_up_description);
        var menu = binding.toolbar.getMenu();
        menu.clear();
        menu.add(R.string.game_3d_source_commands).setOnMenuItemClickListener(item -> {
            new MaterialAlertDialogBuilder(activity).setTitle(R.string.game_3d_source_commands)
                    .setMessage(helpText).setPositiveButton(android.R.string.ok, null).show();
            return true;
        });
        menu.add(R.string.game_3d_source_targets).setOnMenuItemClickListener(item -> {
            var alert = new MaterialAlertDialogBuilder(activity).setTitle(R.string.game_3d_source_targets)
                    .setNegativeButton(android.R.string.cancel, null);
            if (targets.isEmpty()) {
                alert.setMessage(R.string.game_3d_source_no_targets);
            } else {
                alert.setItems(targets.stream().map(target -> target.name() + " (#" + target.id() + ")")
                        .toArray(String[]::new), (selectionDialog, which) -> {
                    var clipboard = activity.getSystemService(ClipboardManager.class);
                    if (clipboard != null) clipboard.setPrimaryClip(
                            ClipData.newPlainText("ID", targets.get(which).id()));
                    Toast.makeText(activity, R.string.game_3d_source_id_copied, Toast.LENGTH_SHORT).show();
                });
            }
            alert.show();
            return true;
        });

        dialog.setContentView(binding.getRoot(), new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        dialog.setCanceledOnTouchOutside(false);
        Runnable requestClose = () -> {
            if (original.equals(editor.getText().toString())) {
                dialog.dismiss();
            } else {
                new MaterialAlertDialogBuilder(activity).setTitle(R.string.game_3d_source_discard_title)
                        .setNegativeButton(R.string.common_word_cancel, null)
                        .setPositiveButton(R.string.game_3d_exit_discard, (confirm, which) -> dialog.dismiss()).show();
            }
        };
        binding.toolbar.setNavigationOnClickListener(view -> requestClose.run());
        binding.btnCancel.setOnClickListener(view -> requestClose.run());
        dialog.getOnBackPressedDispatcher().addCallback(new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { requestClose.run(); }
        });
        binding.btnSave.setOnClickListener(view -> {
            binding.btnSave.setEnabled(false);
            try {
                owner.apply(event.id(), editor.getText().toString());
                dialog.dismiss();
            } catch (IllegalArgumentException invalid) {
                showError(activity, invalid.getMessage());
            } catch (IOException saveError) {
                showError(activity, activity.getString(R.string.game_3d_source_save_error));
            } finally {
                binding.btnSave.setEnabled(true);
            }
        });
        dialog.setOnDismissListener(ignored -> editor.release());
        var window = dialog.getWindow();
        if (window != null) window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dialog.show();
        if (window != null) window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    public static void showError(Activity activity, String message) {
        new MaterialAlertDialogBuilder(activity).setTitle(R.string.game_3d_source_title)
                .setMessage(message).setPositiveButton(android.R.string.ok, null).show();
    }
}
