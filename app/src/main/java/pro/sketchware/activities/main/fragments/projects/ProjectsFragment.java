package pro.sketchware.activities.main.fragments.projects;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RadioButton;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SearchView;
import androidx.core.view.MenuProvider;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;

import com.besome.sketch.adapters.ProjectsAdapter;
import com.besome.sketch.design.DesignActivity;
import com.besome.sketch.editor.manage.library.ProjectComparator;
import com.besome.sketch.projects.MyProjectSettingActivity;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.transition.MaterialFadeThrough;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import pro.sketchware.editor.StoragePermissionFragment;
import pro.sketchware.core.PreferenceStore;
import pro.sketchware.workspace.RecentProjectsRegistry;
import dev.chrisbanes.insetter.Insetter;
import mod.hey.studios.project.ProjectTracker;
import mod.hey.studios.project.backup.BackupRestoreManager;
import pro.sketchware.R;
import pro.sketchware.activities.game.GameEngineActivity;
import pro.sketchware.activities.main.activities.MainActivity;
import pro.sketchware.databinding.MyprojectsBinding;
import pro.sketchware.databinding.SortProjectDialogBinding;
import pro.sketchware.utility.AdManager;
import pro.sketchware.utility.UI;

public class ProjectsFragment extends StoragePermissionFragment implements pro.sketchware.activities.main.MainSearchable {
    private final ExecutorService executorService = Executors.newSingleThreadExecutor();
    private final List<HashMap<String, Object>> projectsList = new ArrayList<>();
    private MyprojectsBinding binding;
    private ProjectsAdapter projectsAdapter;
    public final ActivityResultLauncher<Intent> openProjectSettings = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
        if (result.getResultCode() == Activity.RESULT_OK) {
            Intent data = result.getData();
            if (data != null) {
                String sc_id = data.getStringExtra("sc_id");
                if (data.getBooleanExtra("is_new", false)) {
                    String projectKind = data.getStringExtra(MyProjectSettingActivity.EXTRA_PROJECT_KIND);
                    if (RecentProjectsRegistry.PROJECT_KIND_GAME_3D.equals(projectKind)) {
                        toGame3DEditor(sc_id);
                    } else if (RecentProjectsRegistry.PROJECT_KIND_GAME_2D.equals(projectKind)) {
                        toGameEngineActivity(sc_id);
                    } else if (!RecentProjectsRegistry.PROJECT_KIND_ANDROID_STUDIO.equals(projectKind)) {
                        toDesignActivity(sc_id);
                    }
                }
                refreshProjectsList();
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).refreshChatProjectsList();
                }
            }
        }
    });
    private PreferenceStore preference;
    private SearchView projectsSearchView;
    private MenuProvider menuProvider;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setEnterTransition(new MaterialFadeThrough());
        setReturnTransition(new MaterialFadeThrough());
        setExitTransition(new MaterialFadeThrough());
        setReenterTransition(new MaterialFadeThrough());
    }

    @Override
    public void b(int requestCode) {
    }

    public void toDesignActivity(String sc_id) {
        Intent intent = new Intent(requireContext(), DesignActivity.class);
        ProjectTracker.setScId(sc_id);
        intent.putExtra("sc_id", sc_id);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        requireActivity().startActivity(intent);
    }

    public void toGame3DEditor(String scId) {
        Intent intent = new Intent(requireContext(), pro.sketchware.activities.game3d.Game3DEditorActivity.class);
        intent.putExtra("sc_id", scId);
        startActivity(intent);
    }

    public void toGameEngineActivity(String sc_id) {
        Intent intent = new Intent(requireContext(), GameEngineActivity.class);
        ProjectTracker.setScId(sc_id);
        DesignActivity.sc_id = sc_id;
        intent.putExtra("sc_id", sc_id);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        requireActivity().startActivity(intent);
    }

    @Override
    public void c(int requestCode) {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + requireContext().getPackageName()));
        startActivity(intent);
    }

    @Override
    public void d() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).s();
        }
    }

    @Override
    public void e() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).s();
        }
    }

    public void toProjectSettingsActivity() {
        toProjectSettingsActivity(RecentProjectsRegistry.PROJECT_KIND_SKETCHWARE);
    }

    public void toProjectSettingsActivity(String projectKind) {
        Intent intent = new Intent(getActivity(), MyProjectSettingActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(MyProjectSettingActivity.EXTRA_PROJECT_KIND, projectKind);
        openProjectSettings.launch(intent);
    }

    public void restoreProject() {
        new BackupRestoreManager(getActivity(), this).restore();
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup parent, Bundle savedInstanceState) {
        binding = MyprojectsBinding.inflate(inflater, parent, false);
        return binding.getRoot();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
        projectsAdapter = null;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        preference = new PreferenceStore(requireContext(), "project");

        ExtendedFloatingActionButton fab = requireActivity().findViewById(R.id.create_new_project);
        fab.setOnClickListener((v) -> showNewProjectTypeDialog());
        Insetter.builder().margin(WindowInsetsCompat.Type.navigationBars()).applyToView(fab);

        binding.swipeRefresh.setOnRefreshListener(this::refreshProjectsList);

        projectsAdapter = new ProjectsAdapter(this, projectsList);
        binding.myprojects.setAdapter(projectsAdapter);
        binding.myprojects.setHasFixedSize(true);

        binding.myprojects.post(this::refreshProjectsList); // wait for RecyclerView to be ready

        UI.addSystemWindowInsetToPadding(binding.specialActionContainer, true, false, true, false);
        UI.addSystemWindowInsetToPadding(binding.loadingContainer, true, false, true, true);
        UI.addSystemWindowInsetToPadding(binding.titleContainer, true, false, true, false);
        UI.addSystemWindowInsetToPadding(binding.myprojects, true, false, true, true);

        binding.nestedScroll.setOnScrollChangeListener((NestedScrollView.OnScrollChangeListener) (v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            if (scrollY > oldScrollY) {
                fab.shrink();
            } else if (scrollY < oldScrollY) {
                fab.extend();
            }
        });

        binding.iconSort.setOnClickListener(v -> showProjectSortingDialog());
        binding.specialAction.getRoot().setOnClickListener(v -> restoreProject());

        menuProvider = new MenuProvider() {
            @Override
            public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater menuInflater) {
                menuInflater.inflate(R.menu.projects_fragment_menu, menu);
                projectsSearchView = (SearchView) menu.findItem(R.id.searchProjects).getActionView();
                if (projectsSearchView != null) {
                    projectsSearchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
                        @Override
                        public boolean onQueryTextChange(String s) {
                            // The search bar is shared by every tab; the activity passes it to the one shown

                            if (getActivity() instanceof MainActivity mainActivity) {
                                mainActivity.handleMainSearchQuery(s);
                            } else {
                                onMainSearch(s);
                            }
                            return true;
                        }

                        @Override
                        public boolean onQueryTextSubmit(String s) {
                            return false;
                        }
                    });
                }
            }

            @Override
            public boolean onMenuItemSelected(@NonNull MenuItem menuItem) {
                return false;
            }
        };

        requireActivity().addMenuProvider(menuProvider, getViewLifecycleOwner(), androidx.lifecycle.Lifecycle.State.RESUMED);

        if (getActivity() != null) {
            AdManager.loadBanner(requireActivity(), binding.adContainer);
        }
    }

    private void showNewProjectTypeDialog() {
        if (!c() && getActivity() instanceof MainActivity mainActivity) {
            mainActivity.s();
            return;
        }
        View dialogView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_new_project_type, null);
        var dialog = new MaterialAlertDialogBuilder(requireActivity())
                .setTitle(R.string.myprojects_list_menu_title_create_a_new_project)
                .setView(dialogView)
                .create();

        dialogView.findViewById(R.id.project_type_native).setOnClickListener(v -> {
            dialog.dismiss();
            toProjectSettingsActivity(RecentProjectsRegistry.PROJECT_KIND_SKETCHWARE);
        });
        dialogView.findViewById(R.id.project_type_android_studio).setOnClickListener(v -> {
            dialog.dismiss();
            toProjectSettingsActivity(RecentProjectsRegistry.PROJECT_KIND_ANDROID_STUDIO);
        });
        View game2dCard = dialogView.findViewById(R.id.project_type_game_2d);
        if (game2dCard != null) {
            game2dCard.setOnClickListener(v -> {
                dialog.dismiss();
                toProjectSettingsActivity(RecentProjectsRegistry.PROJECT_KIND_GAME_2D);
            });
        }
        dialogView.findViewById(R.id.project_type_game_3d).setOnClickListener(v -> {
            dialog.dismiss();
            toProjectSettingsActivity(RecentProjectsRegistry.PROJECT_KIND_GAME_3D);
        });
        dialog.show();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (getActivity() == null) return;
        if (hidden) {
            requireActivity().removeMenuProvider(menuProvider);
        } else {
            requireActivity().addMenuProvider(menuProvider, getViewLifecycleOwner(), androidx.lifecycle.Lifecycle.State.RESUMED);
        }
    }

    private String searchQuery = "";

    @Override
    public void onMainSearch(String query) {
        searchQuery = query == null ? "" : query;
        if (projectsAdapter != null) {
            projectsAdapter.filterData(searchQuery);
        }
    }

    public void refreshProjectsList() {
        Activity host = getActivity();
        MyprojectsBinding currentView = binding;
        ProjectsAdapter adapter = projectsAdapter;
        if (host == null || currentView == null || adapter == null || !isAdded()) return;

        if (!c()) {
            currentView.swipeRefresh.setRefreshing(false);
            if (host instanceof MainActivity mainActivity) {
                mainActivity.s();
            }
            return;
        }

        int sortBy = preference.d("sortBy");
        String pinnedId = preference.a("pinnedProject", "-1");
        executorService.execute(() -> {
            List<HashMap<String, Object>> loadedProjects = RecentProjectsRegistry.a();
            loadedProjects.sort(new ProjectComparator(sortBy, pinnedId));
            host.runOnUiThread(() -> {
                // The request can finish after this fragment's old view has been destroyed.
                if (binding != currentView || projectsAdapter != adapter || host.isFinishing()) return;
                currentView.swipeRefresh.setRefreshing(false);
                if (currentView.loadingContainer.getVisibility() == View.VISIBLE) {
                    currentView.loadingContainer.setVisibility(View.GONE);
                    currentView.myprojects.setVisibility(View.VISIBLE);
                }
                projectsList.clear();
                projectsList.addAll(loadedProjects);
                adapter.filterData(searchQuery);
            });
        });
    }

    private void showProjectSortingDialog() {
        MaterialAlertDialogBuilder dialog = new MaterialAlertDialogBuilder(requireActivity());
        dialog.setTitle("Sort options");

        SortProjectDialogBinding dialogBinding = SortProjectDialogBinding.inflate(LayoutInflater.from(requireActivity()));
        RadioButton sortByName = dialogBinding.sortByName;
        RadioButton sortByID = dialogBinding.sortByID;
        RadioButton sortOrderAsc = dialogBinding.sortOrderAsc;
        RadioButton sortOrderDesc = dialogBinding.sortOrderDesc;

        int storedValue = preference.a("sortBy", ProjectComparator.DEFAULT);
        if ((storedValue & ProjectComparator.SORT_BY_NAME) == ProjectComparator.SORT_BY_NAME) {
            sortByName.setChecked(true);
        } else if ((storedValue & ProjectComparator.SORT_BY_ID) == ProjectComparator.SORT_BY_ID) {
            sortByID.setChecked(true);
        }
        if ((storedValue & ProjectComparator.SORT_ORDER_ASCENDING) == ProjectComparator.SORT_ORDER_ASCENDING) {
            sortOrderAsc.setChecked(true);
        } else if ((storedValue & ProjectComparator.SORT_ORDER_DESCENDING) == ProjectComparator.SORT_ORDER_DESCENDING) {
            sortOrderDesc.setChecked(true);
        }

        dialog.setView(dialogBinding.getRoot());
        dialog.setPositiveButton("Save", (v, which) -> {
            int sortValue = 0;
            if (sortByName.isChecked()) {
                sortValue |= ProjectComparator.SORT_BY_NAME;
            }
            if (sortByID.isChecked()) {
                sortValue |= ProjectComparator.SORT_BY_ID;
            }
            if (sortOrderAsc.isChecked()) {
                sortValue |= ProjectComparator.SORT_ORDER_ASCENDING;
            }
            if (sortOrderDesc.isChecked()) {
                sortValue |= ProjectComparator.SORT_ORDER_DESCENDING;
            }
            preference.a("sortBy", sortValue, true);
            v.dismiss();
            refreshProjectsList();
        });
        dialog.setNegativeButton("Cancel", null);
        dialog.show();
    }
}
