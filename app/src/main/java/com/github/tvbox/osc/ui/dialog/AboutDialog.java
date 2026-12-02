package com.github.tvbox.osc.ui.dialog;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.text.SpannableString;
import android.text.method.LinkMovementMethod;
import android.text.style.URLSpan;
import android.text.util.Linkify;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.FragmentActivity;

import com.github.tvbox.osc.BuildConfig;
import com.github.tvbox.osc.R;
import com.github.tvbox.osc.update.AppUpdate;
import com.github.tvbox.osc.analytics.UsageAnalytics;

public class AboutDialog extends BaseDialog {

    public AboutDialog(@NonNull FragmentActivity activity) {
        super(activity, R.style.CustomDialogStyleDim);
        setContentView(R.layout.dialog_about);
        TextView version = findViewById(R.id.about_version);
        version.setText(activity.getString(R.string.about_version, BuildConfig.VERSION_NAME));
        bindProjectLinks(activity);
        View analytics = findViewById(R.id.about_usage_analytics);
        analytics.setVisibility(UsageAnalytics.isConfigured() ? View.VISIBLE : View.GONE);
        analytics.setOnClickListener(view -> {
            dismiss();
            UsageAnalytics.showSettings(activity);
        });
        findViewById(R.id.about_close).setOnClickListener(view -> dismiss());
        findViewById(R.id.about_check_update).setOnClickListener(view -> {
            dismiss();
            AppUpdate.checkManually(activity);
        });
    }

    private void bindProjectLinks(FragmentActivity activity) {
        TextView content = findViewById(R.id.about_content);
        SpannableString text = new SpannableString(content.getText());
        Linkify.addLinks(text, Linkify.WEB_URLS);
        for (URLSpan link : text.getSpans(0, text.length(), URLSpan.class)) {
            int start = text.getSpanStart(link);
            int end = text.getSpanEnd(link);
            int flags = text.getSpanFlags(link);
            text.removeSpan(link);
            text.setSpan(new URLSpan(link.getURL()) {
                @Override
                public void onClick(View view) {
                    try {
                        activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(getURL())));
                    } catch (ActivityNotFoundException | SecurityException error) {
                        Toast.makeText(activity, R.string.about_browser_unavailable, Toast.LENGTH_SHORT).show();
                    }
                }
            }, start, end, flags);
        }
        content.setText(text);
        content.setMovementMethod(LinkMovementMethod.getInstance());
    }
}
