package com.besome.sketch.editor.logic;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.util.AttributeSet;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;

import pro.sketchware.editor.SizeChangeListener;
import mod.hey.studios.util.Helper;
import pro.sketchware.R;
import pro.sketchware.databinding.PalettesSearchDialogBinding;
import pro.sketchware.utility.TranslationFunction;

public class PaletteSelector extends RecyclerView {

    private final Context context;

    private final String[] MainCategoriesNames = {
            Helper.getResString(R.string.block_category_var),
            Helper.getResString(R.string.block_category_list),
            Helper.getResString(R.string.block_category_control),
            Helper.getResString(R.string.block_category_operator),
            Helper.getResString(R.string.block_category_math),
            Helper.getResString(R.string.block_category_file),
            Helper.getResString(R.string.block_category_view_func),
            Helper.getResString(R.string.block_category_component_func),
            Helper.getResString(R.string.xml_strings),
            Helper.getResString(R.string.block_category_moreblock)
    };

    private final int[] MainCategoriesColors = {
            0xffee7d16, 0xffcc5b22, 0xffe1a92a,
            0xff5cb722, 0xff23b9a9, 0xffa1887f,
            0xff4a6cd4, 0xff2ca5e2, 0xff7c83db,
            0xff8a55d7
    };

    private final int[] MainCategoriesIds = {
            0, 1, 2, 3, 4, 5, 6, 7, -1, 8
    };

    private String searchValue = "";
    private PaletteSelectorAdapter paletteAdapter;
    private final List<paletteSelectorRecord> allPalettes = new ArrayList<>();
    private List<paletteSelectorRecord> customPalettes;

    public PaletteSelector(Context context, AttributeSet attrs) {
        super(context, attrs);
        this.context = context;
    }

    private void initialize(SizeChangeListener onBlockCategorySelectListener) {
        paletteAdapter = new PaletteSelectorAdapter(this, onBlockCategorySelectListener);
        setAdapter(paletteAdapter);

        Executors.newSingleThreadExecutor().execute(() ->
                new Handler(Looper.getMainLooper()).post(this::initializePalettes)
        );
    }

    public void setCustomPalettes(int[] ids, String[] names, int[] colors) {
        if (ids == null || names == null || colors == null) {
            this.customPalettes = null;
        } else {
            int count = Math.min(ids.length, Math.min(names.length, colors.length));
            List<paletteSelectorRecord> list = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                list.add(new paletteSelectorRecord(ids[i], names[i], colors[i]));
            }
            this.customPalettes = list;
        }
        this.searchValue = "";
        if (paletteAdapter != null) {
            initializePalettes();
        }
    }

    private void initializePalettes() {
        allPalettes.clear();
        if (customPalettes != null) {
            allPalettes.addAll(customPalettes);
        } else {
            for (int i = 0; i < MainCategoriesNames.length; i++) {
                allPalettes.add(new paletteSelectorRecord(MainCategoriesIds[i], MainCategoriesNames[i], MainCategoriesColors[i]));
            }

            new mod.agus.jcoderz.editor.manage.block.palette.PaletteSelector()
                    .getPaletteSelector()
                    .forEach(this::addDynamicPalette);
        }
        showMatches();
    }

    private List<paletteSelectorRecord> matchingPalettes(String query) {
        // Validation and rendering both search the complete catalog, never the previous results.
        return PaletteSearch.filter(allPalettes, query, paletteSelectorRecord::text);
    }

    private void showMatches() {
        paletteAdapter.setPalettes(matchingPalettes(searchValue));
        if (paletteAdapter.getItemCount() > 0) {
            paletteAdapter.selectPosition(0);
        }
    }

    public void performClickPalette(int tag) {
        paletteAdapter.selectPaletteById(tag);
    }

    private void addDynamicPalette(HashMap<String, Object> paletteMap) {
        String text = Objects.requireNonNull(paletteMap.get("text")).toString();
        int index = Integer.parseInt(Objects.requireNonNull(paletteMap.get("index")).toString());
        int color = Integer.parseInt(Objects.requireNonNull(paletteMap.get("color")).toString());
        allPalettes.add(new paletteSelectorRecord(index, text, color));
    }

    public void showSearchDialog() {
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(context);
        PalettesSearchDialogBinding binding = PalettesSearchDialogBinding.inflate(((Activity) context).getLayoutInflater());

        dialog.setTitle(Helper.getResString(R.string.search_in_palettes_dialog_title));
        dialog.setPositiveButton(Helper.getResString(R.string.search), (v1, which) ->
                startSearch(Helper.getText(binding.edittextSearchValue).trim()));
        dialog.setNegativeButton(Helper.getResString(R.string.cancel), null);
        if (!searchValue.isEmpty()) {
            dialog.setNeutralButton(Helper.getResString(R.string.restore), (v1, which) -> startSearch(""));
        }
        dialog.setView(binding.getRoot());
        binding.edittextSearchValue.setText(searchValue);
        AlertDialog alert = dialog.show();
        View searchButton = alert.getButton(DialogInterface.BUTTON_POSITIVE);
        binding.edittextSearchValue.addTextChangedListener(new SimpleTextWatcher(s ->
                searchButton.setEnabled(validateSearch(s.toString(), binding.textInputLayoutSearch))));
        searchButton.setEnabled(validateSearch(searchValue, binding.textInputLayoutSearch));
    }

    private boolean validateSearch(String query, TextInputLayout layout) {
        boolean valid = query.trim().isEmpty() || !matchingPalettes(query).isEmpty();
        layout.setError(valid ? null : Helper.getResString(R.string.search_error_message));
        return valid;
    }

    private void startSearch(String query) {
        searchValue = query;
        showMatches();
    }

    public void setOnBlockCategorySelectListener(SizeChangeListener listener) {
        initialize(listener);
    }

    public record paletteSelectorRecord(int index, String text, int color) {
    }

    public record SimpleTextWatcher(
            java.util.function.Consumer<CharSequence> onTextChanged) implements android.text.TextWatcher {

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void afterTextChanged(Editable s) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
            onTextChanged.accept(s);
        }
    }
}
