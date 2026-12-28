package ru.easty.androidx.safepp;

import android.content.Context;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import ru.easty.androidx.safepp.database.FieldType;

final class FieldTypes {
    private FieldTypes() {}

    static Spinner selector(Context context, FieldType current) {
        Spinner spinner = new Spinner(context);
        String[] names = {context.getString(R.string.type_text), context.getString(R.string.type_number),
                context.getString(R.string.type_date), context.getString(R.string.type_expiry)};
        var adapter = new ArrayAdapter<>(context, R.layout.type_choice, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setBackgroundTintList(null);
        spinner.setBackgroundResource(R.drawable.outlined);
        spinner.setAdapter(adapter);
        spinner.setSelection(current.ordinal());
        spinner.setMinimumHeight(Math.round(48 * context.getResources().getDisplayMetrics().density));
        spinner.setContentDescription(context.getString(R.string.field_type));
        spinner.setSaveEnabled(false);
        return spinner;
    }
}
