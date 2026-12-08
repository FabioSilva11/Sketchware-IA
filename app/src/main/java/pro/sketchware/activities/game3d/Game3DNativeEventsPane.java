package pro.sketchware.activities.game3d;

import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.color.MaterialColors;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.function.Consumer;

import pro.sketchware.R;

/** Only executable 3D events; identical card resource used by the 2D Eventos list. */
final class Game3DNativeEventsPane {
    private Game3DNativeEventsPane() { }

    static void render(LinearLayout parent, String sceneTitle, JsonObject program, Consumer<String> open) {
        parent.removeAllViews();
        row(parent, sceneTitle, program, "start", "Ao iniciar", R.drawable.ic_mtrl_code, open);
        row(parent, sceneTitle, program, "update", "Ao atualizar", R.drawable.ic_mtrl_run, open);
    }

    private static void row(LinearLayout parent, String sceneTitle, JsonObject program,
                            String event, String title, int icon, Consumer<String> open) {
        View card = LayoutInflater.from(parent.getContext()).inflate(R.layout.fr_logic_list_item, parent, false);
        ((ImageView) card.findViewById(R.id.img_icon)).setImageResource(icon);
        ((TextView) card.findViewById(R.id.tv_target_type)).setText("Cena 3D");
        ((TextView) card.findViewById(R.id.tv_target_id)).setText(sceneTitle);
        TextView name = card.findViewById(R.id.tv_event_name);
        name.setVisibility(View.VISIBLE);
        name.setText(title);
        name.setTextSize(12.5f);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(MaterialColors.getColor(card, R.attr.colorOnSurfaceVariant));
        JsonElement sequence = program.get(event);
        int count = sequence != null && sequence.isJsonArray() ? sequence.getAsJsonArray().size() : 0;
        ((TextView) card.findViewById(R.id.tv_event_text)).setText(
                count == 0 ? "Nenhum bloco" : count + (count == 1 ? " bloco" : " blocos"));
        card.findViewById(R.id.img_preview).setVisibility(View.GONE);
        card.findViewById(R.id.img_menu).setVisibility(View.GONE);
        if (open != null) {
            card.setContentDescription("Editar blocos: " + title);
            card.setClickable(true);
            card.setFocusable(true);
            card.setOnClickListener(view -> open.accept(event));
        }
        parent.addView(card);
    }
}
