package com.wechatglass;

import android.content.Context;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Root for the Miuix settings page. A section header opens a white rounded card
 * and every following row is routed into that card, giving each group its own
 * Miuix surface instead of one giant card containing the whole page.
 */
final class MiuixSectionLayout extends LinearLayout {

    static final class SectionHeader extends TextView {
        SectionHeader(Context context) {
            super(context);
        }
    }

    private LinearLayout currentCard;

    MiuixSectionLayout(Context context) {
        super(context);
        setOrientation(VERTICAL);
    }

    @Override
    public void addView(View child) {
        addView(child, -1, generateDefaultLayoutParams());
    }

    @Override
    public void addView(View child, int index) {
        addView(child, index, generateDefaultLayoutParams());
    }

    @Override
    public void addView(View child, ViewGroup.LayoutParams params) {
        addView(child, -1, params);
    }

    @Override
    public void addView(View child, int index, ViewGroup.LayoutParams params) {
        if (child instanceof SectionHeader) {
            currentCard = null;
            super.addView(child, index, params);
            LinearLayout card = new LinearLayout(getContext());
            card.setOrientation(VERTICAL);
            card.setBackground(Miuix.round(getContext(), Miuix.card(getContext()), 24f));
            int p = Math.round(14f * getResources().getDisplayMetrics().density);
            card.setPadding(p, p, p, p);
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.bottomMargin = Math.round(14f * getResources().getDisplayMetrics().density);
            super.addView(card, cardLp);
            currentCard = card;
            return;
        }
        if (currentCard != null) {
            currentCard.addView(child, -1, params);
            return;
        }
        super.addView(child, index, params);
    }
}
