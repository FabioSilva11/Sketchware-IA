package pro.sketchware.activities.main.fragments.projects_store;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.fragment.app.Fragment;

import com.besome.sketch.design.DesignActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.shape.MaterialShapeDrawable;
import com.google.android.material.tabs.TabLayout;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import mod.hey.studios.project.ProjectTracker;
import mod.hey.studios.project.backup.BackupFactory;
import pro.sketchware.R;
import pro.sketchware.activities.game.GameEngineActivity;
import pro.sketchware.activities.main.MainSearchable;
import pro.sketchware.activities.studio.AndroidStudioProjectActivity;
import pro.sketchware.databinding.FragmentProjectsStoreBinding;
import pro.sketchware.utility.AdManager;
import pro.sketchware.workspace.RecentProjectsRegistry;

public class ProjectsStoreFragment extends Fragment implements MainSearchable {
    private static final String ROOT = "project_templates";

    private record Model(
            String title,
            String asset,
            boolean androidStudio,
            @DrawableRes int iconRes,
            String description) {}

    private FragmentProjectsStoreBinding binding;
    private ViewTreeObserver.OnGlobalLayoutListener navigationInsetListener;
    private TemplateAdapter sketchwareAdapter;
    private TemplateAdapter studioAdapter;
    private final List<Model> allSketchwareModels = new ArrayList<>();
    private final List<Model> allStudioModels = new ArrayList<>();
    private boolean sketchwareLoadFailed;
    private boolean studioLoadFailed;
    private boolean studio;
    private boolean importing;
    private boolean waitingForAd;
    private String query = "";

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup parent, Bundle state) {
        binding = FragmentProjectsStoreBinding.inflate(inflater, parent, false);

        binding.storeTabs.addTab(binding.storeTabs.newTab().setText(R.string.store_tab_sketchware), !studio);
        binding.storeTabs.addTab(binding.storeTabs.newTab().setText(R.string.store_tab_studio), studio);

        sketchwareAdapter = new TemplateAdapter(inflater, R.layout.item_project_template);
        studioAdapter = new TemplateAdapter(inflater, R.layout.item_project_template_studio);

        binding.listSketchware.setAdapter(sketchwareAdapter);
        binding.listStudio.setAdapter(studioAdapter);

        binding.listSketchware.setOnItemClickListener((list, row, position, id) ->
                onTemplateClicked(sketchwareAdapter.getItem(position)));
        binding.listStudio.setOnItemClickListener((list, row, position, id) ->
                onTemplateClicked(studioAdapter.getItem(position)));

        setupNavigationInset();

        binding.storeTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                studio = tab.getPosition() == 1;
                updateActiveTabUi();
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {}

            @Override
            public void onTabReselected(TabLayout.Tab tab) {}
        });

        loadAllTemplates();
        applyFilterAndRefresh();
        return binding.getRoot();
    }

    @Override
    public void onMainSearch(String value) {
        query = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (binding != null) {
            applyFilterAndRefresh();
        }
    }

    @Override
    public void onDestroyView() {
        if (binding != null && navigationInsetListener != null) {
            binding.storeCatalog.getViewTreeObserver().removeOnGlobalLayoutListener(navigationInsetListener);
        }
        navigationInsetListener = null;
        sketchwareAdapter = null;
        studioAdapter = null;
        binding = null;
        super.onDestroyView();
    }

    private void setupNavigationInset() {
        View bottomNav = requireActivity().findViewById(R.id.bottom_nav);
        if (bottomNav == null) return;
        int[] catalogLocation = new int[2];
        int[] navLocation = new int[2];
        navigationInsetListener = () -> {
            if (binding == null || !isAdded()) return;
            binding.storeCatalog.getLocationInWindow(catalogLocation);
            bottomNav.getLocationInWindow(navLocation);
            int overlap = bottomNav.isShown()
                    ? Math.max(0, catalogLocation[1] + binding.storeCatalog.getHeight() - navLocation[1])
                    : 0;
            int bottomPadding = dp(12) + overlap;
            applyListBottomPadding(binding.listSketchware, bottomPadding);
            applyListBottomPadding(binding.listStudio, bottomPadding);
        };
        binding.storeCatalog.getViewTreeObserver().addOnGlobalLayoutListener(navigationInsetListener);
    }

    private void applyListBottomPadding(ListView listView, int bottomPadding) {
        if (listView.getPaddingBottom() != bottomPadding) {
            listView.setPadding(
                    listView.getPaddingLeft(),
                    listView.getPaddingTop(),
                    listView.getPaddingRight(),
                    bottomPadding);
        }
    }

    private void loadAllTemplates() {
        allSketchwareModels.clear();
        allStudioModels.clear();
        sketchwareLoadFailed = !loadCategoryTemplates(false, allSketchwareModels);
        studioLoadFailed = !loadCategoryTemplates(true, allStudioModels);
    }

    private boolean loadCategoryTemplates(boolean isStudio, List<Model> out) {
        String folder = ROOT + (isStudio ? "/studio" : "/sketchware");
        try {
            String[] files = requireContext().getAssets().list(folder);
            if (files == null) return true;
            Arrays.sort(files);
            for (String file : files) {
                String lower = file.toLowerCase(Locale.ROOT);
                String matchedExtension = null;
                if (lower.endsWith(".swb")) {
                    matchedExtension = ".swb";
                } else if (isStudio && lower.endsWith(".zip")) {
                    matchedExtension = ".zip";
                }
                if (matchedExtension == null) continue;
                String title = file.substring(0, file.length() - matchedExtension.length());
                out.add(new Model(
                        title,
                        folder + "/" + file,
                        isStudio,
                        resolveTemplateIcon(title, isStudio),
                        resolveTemplateDescription(requireContext(), title, isStudio)));
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private void applyFilterAndRefresh() {
        if (binding == null) return;
        sketchwareAdapter.setItems(filterModels(allSketchwareModels));
        studioAdapter.setItems(filterModels(allStudioModels));
        updateActiveTabUi();
    }

    private List<Model> filterModels(List<Model> source) {
        if (query.isEmpty()) return new ArrayList<>(source);
        List<Model> filtered = new ArrayList<>();
        for (Model model : source) {
            if (model.title().toLowerCase(Locale.ROOT).contains(query)
                    || model.description().toLowerCase(Locale.ROOT).contains(query)) {
                filtered.add(model);
            }
        }
        return filtered;
    }

    private void updateActiveTabUi() {
        if (binding == null) return;
        TemplateAdapter activeAdapter = studio ? studioAdapter : sketchwareAdapter;
        int count = activeAdapter.getCount();
        boolean loadFailed = studio ? studioLoadFailed : sketchwareLoadFailed;

        binding.listSketchware.setVisibility(!studio && count > 0 ? View.VISIBLE : View.GONE);
        binding.listStudio.setVisibility(studio && count > 0 ? View.VISIBLE : View.GONE);
        binding.storeEmptyContainer.setVisibility(count == 0 ? View.VISIBLE : View.GONE);

        if (loadFailed) {
            binding.storeEmptyText.setText(R.string.store_load_error);
        } else if (!query.isEmpty()) {
            binding.storeEmptyText.setText(R.string.store_empty_search);
        } else {
            binding.storeEmptyText.setText(R.string.store_empty_category);
        }

        binding.storeCountBadge.setText(getString(
                count == 1 ? R.string.store_models_count_one : R.string.store_models_count_many,
                count));
    }

    private void onTemplateClicked(@Nullable Model model) {
        if (model == null) return;
        showDetails(model.title(), model.asset(), model.androidStudio());
    }

    private void showDetails(String title, String asset, boolean androidStudio) {
        if (importing || waitingForAd) return;
        var context = requireContext();
        var icon = AppCompatResources.getDrawable(context, R.drawable.ic_mtrl_circle_play).mutate();
        icon.setTint(context.getColor(R.color.chat_accent));
        var background = new MaterialShapeDrawable();
        background.setCornerSize(dp(28));
        background.setTint(context.getColor(R.color.chat_surface));
        String format = getString(androidStudio
                ? R.string.template_format_studio : R.string.template_format_sketchware);
        new MaterialAlertDialogBuilder(context)
                .setBackground(background)
                .setIcon(icon)
                .setTitle(title)
                .setMessage(getString(R.string.template_unlock_message, format))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.template_watch_video,
                        (dialog, which) -> unlockModel(asset, androidStudio))
                .show();
    }

    private void unlockModel(String asset, boolean androidStudio) {
        if (importing || waitingForAd) return;
        waitingForAd = true;
        AdManager.showTemplateReward(requireActivity(), completed -> {
            waitingForAd = false;
            if (!isAdded() || getView() == null || requireActivity().isFinishing()) return;
            if (completed) {
                importModel(asset, androidStudio);
            } else {
                new AlertDialog.Builder(requireContext())
                        .setMessage("O vídeo não foi concluído. Tente novamente para usar o modelo.")
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            }
        });
    }

    private void importModel(String asset, boolean androidStudio) {
        if (importing || waitingForAd) return;
        importing = true;
        var activity = requireActivity();
        var context = activity.getApplicationContext();
        new Thread(() -> {
            File archive = null;
            try {
                String suffix = asset.toLowerCase(Locale.ROOT).endsWith(".zip") ? ".zip" : ".swb";
                archive = File.createTempFile("template-", suffix, context.getCacheDir());
                try (var input = context.getAssets().open(asset);
                     var output = Files.newOutputStream(archive.toPath())) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                }
                String id = RecentProjectsRegistry.b();
                BackupFactory backup = new BackupFactory(id);
                backup.setBackupLocalLibs(true);
                if (androidStudio) backup.restoreAndroidStudioProject(archive);
                else backup.restore(archive);
                if (!backup.isRestoreSuccess()) throw new IOException(backup.getError());
                var restoredMetadata = RecentProjectsRegistry.b(id);
                activity.runOnUiThread(() -> {
                    importing = false;
                    if (!isAdded() || activity.isFinishing()) return;
                    Intent intent;
                    if (androidStudio || RecentProjectsRegistry.isAndroidStudioProject(restoredMetadata)) {
                        intent = new Intent(activity, AndroidStudioProjectActivity.class)
                                .putExtra(AndroidStudioProjectActivity.EXTRA_SC_ID, id);
                    } else if (RecentProjectsRegistry.isGame3DProject(restoredMetadata)) {
                        intent = new Intent(activity, pro.sketchware.activities.game3d.Game3DEditorActivity.class)
                                .putExtra("sc_id", id);
                    } else if (RecentProjectsRegistry.isGameProject(restoredMetadata)) {
                        ProjectTracker.setScId(id);
                        DesignActivity.sc_id = id;
                        intent = new Intent(activity, GameEngineActivity.class).putExtra("sc_id", id);
                    } else {
                        ProjectTracker.setScId(id);
                        intent = new Intent(activity, DesignActivity.class).putExtra("sc_id", id);
                    }
                    startActivity(intent);
                });
            } catch (IOException | RuntimeException e) {
                activity.runOnUiThread(() -> {
                    importing = false;
                    if (!isAdded() || activity.isFinishing()) return;
                    new AlertDialog.Builder(activity)
                            .setMessage("Não foi possível importar o modelo.")
                            .setPositiveButton(android.R.string.ok, null).show();
                });
            } finally {
                if (archive != null) archive.delete();
            }
        }, "project-template-import").start();
    }

    @DrawableRes
    private static int resolveTemplateIcon(String title, boolean isStudio) {
        String lower = title.toLowerCase(Locale.ROOT);
        if (lower.contains("receita")) return R.drawable.ic_mtrl_tune;
        if (lower.contains("desconto") || lower.contains("calculadora")) return R.drawable.ic_mtrl_numbers;
        if (lower.contains("caracteres") || lower.contains("palavras")) return R.drawable.ic_mtrl_formattext;
        if (lower.contains("temperatura")) return R.drawable.ic_mtrl_swap_vertical;
        if (lower.contains("tempo")) return R.drawable.ic_mtrl_timer;
        if (lower.contains("combust") || lower.contains("orçamento") || lower.contains("orcamento")) {
            return R.drawable.ic_mtrl_payment;
        }
        if (lower.contains("código") || lower.contains("codigo")) return R.drawable.ic_mtrl_key;
        if (lower.contains("divisor")) return R.drawable.ic_mtrl_group;
        if (lower.contains("tinta") || lower.contains("cromático") || lower.contains("cromatico")) {
            return R.drawable.ic_mtrl_palette;
        }
        if (lower.contains("área") || lower.contains("area")) return R.drawable.ic_mtrl_square;
        if (lower.contains("economia") || lower.contains("meta")) return R.drawable.ic_mtrl_star;
        if (lower.contains("notas") || lower.contains("média") || lower.contains("media")) {
            return R.drawable.ic_mtrl_checklist;
        }
        if (lower.contains("2048") || lower.contains("sudoku")) return R.drawable.ic_mtrl_grid;
        if (lower.contains("orbital") || lower.contains("defesa")) return R.drawable.ic_mtrl_target;
        if (lower.contains("robô") || lower.contains("robo")) return R.drawable.ic_mtrl_puzzle;
        return isStudio ? R.drawable.ic_mtrl_android : R.drawable.ic_mtrl_block;
    }

    private static String resolveTemplateDescription(Context context, String title, boolean isStudio) {
        String lower = title.toLowerCase(Locale.ROOT);
        if (lower.contains("receita")) return "Recalcule porções e medidas de ingredientes na hora.";
        if (lower.contains("desconto")) return "Calcule preços finais e economia em porcentagens.";
        if (lower.contains("caracteres")) return "Conte letras, palavras e tamanho de textos ao vivo.";
        if (lower.contains("temperatura")) return "Converta entre Celsius, Fahrenheit e Kelvin.";
        if (lower.contains("tempo")) return "Transforme segundos, minutos, horas e dias.";
        if (lower.contains("combust")) return "Estime consumo médio e gasto por viagem.";
        if (lower.contains("código") || lower.contains("codigo")) return "Jogo lógico de adivinhação e combinação secreta.";
        if (lower.contains("divisor")) return "Divida valores e gorjetas entre várias pessoas.";
        if (lower.contains("tinta")) return "Calcule litros e demãos necessários por parede.";
        if (lower.contains("palavras")) return "Desafio interativo de descoberta de palavras.";
        if (lower.contains("área") || lower.contains("area")) return "Calcule medidas e superfícies de formas geométricas.";
        if (lower.contains("economia")) return "Acompanhe metas financeiras e progresso salvo.";
        if (lower.contains("notas")) return "Calcule médias escolares com pesos e aprovação.";
        if (lower.contains("orçamento") || lower.contains("orcamento")) return "Controle entradas, despesas e saldo restante.";
        if (lower.contains("2048")) return "Puzzle numérico clássico com deslize e pontuação.";
        if (lower.contains("orbital")) return "Jogo arcade de defesa espacial e reflexos rápidos.";
        if (lower.contains("cromático") || lower.contains("cromatico")) return "Quebra-cabeça visual de cores e combinações.";
        if (lower.contains("robô") || lower.contains("robo")) return "Desafio estratégico de trajetória e obstáculos.";
        if (lower.contains("sudoku")) return "Tabuleiro clássico de lógica numérica diária.";
        return context.getString(isStudio
                ? R.string.template_desc_studio_default
                : R.string.template_desc_sketchware_default);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static final class TemplateAdapter extends BaseAdapter {
        private final LayoutInflater inflater;
        @LayoutRes
        private final int layoutRes;
        private final List<Model> items = new ArrayList<>();

        TemplateAdapter(LayoutInflater inflater, @LayoutRes int layoutRes) {
            this.inflater = inflater;
            this.layoutRes = layoutRes;
        }

        void setItems(List<Model> newItems) {
            items.clear();
            items.addAll(newItems);
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Model getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView;
            ViewHolder holder;
            if (row == null) {
                row = inflater.inflate(layoutRes, parent, false);
                holder = new ViewHolder(row);
                row.setTag(holder);
            } else {
                holder = (ViewHolder) row.getTag();
            }

            Model model = getItem(position);
            holder.title.setText(model.title());
            holder.description.setText(model.description());
            holder.icon.setImageResource(model.iconRes());
            return row;
        }

        private static final class ViewHolder {
            final ImageView icon;
            final TextView title;
            final TextView description;

            ViewHolder(View row) {
                icon = row.findViewById(R.id.template_icon);
                title = row.findViewById(R.id.template_title);
                description = row.findViewById(R.id.template_description);
            }
        }
    }
}
