package com.github.tvbox.osc.ui.adapter;

import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.chad.library.adapter.base.BaseQuickAdapter;
import com.chad.library.adapter.base.BaseViewHolder;
import com.github.tvbox.osc.R;

import java.util.ArrayList;

public class GridFilterKVAdapter extends BaseQuickAdapter<String, BaseViewHolder> {
    private int selectedPosition = -1;

    public GridFilterKVAdapter() {
        super(R.layout.item_grid_filter_value, new ArrayList<>());
    }

    @Override
    protected void convert(BaseViewHolder helper, String item) {
        helper.setText(R.id.filterValue, item);
        TextView value = helper.getView(R.id.filterValue);
        boolean selected = helper.getAdapterPosition() == selectedPosition && selectedPosition >= 0;
        value.getPaint().setFakeBoldText(selected);
        value.setTextColor(ContextCompat.getColor(value.getContext(),
                selected ? R.color.color_02F8E1 : R.color.color_FFFFFF));
    }

    public void setSelectedPosition(int position) {
        int previous = selectedPosition;
        selectedPosition = position;
        if (previous >= 0) notifyItemChanged(previous);
        if (position >= 0) notifyItemChanged(position);
    }
}
