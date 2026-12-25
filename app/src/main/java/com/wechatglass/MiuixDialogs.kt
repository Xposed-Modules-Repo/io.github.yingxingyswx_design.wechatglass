package com.wechatglass

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.ImageView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/** Callback for {@link MiuixDialogs#showOptionList}. */
interface OnOptionSelected {
    fun onSelected(index: Int)
}

/** All app dialogs in Miuix mode. Material mode keeps using M3EDialog. */
object MiuixDialogs {

    @JvmStatic
    fun showMessage(
        activity: Activity,
        title: String?,
        message: String,
        positive: String?,
        onPositive: Runnable?,
        negative: String?,
        onNegative: Runnable?,
        positiveIsError: Boolean,
        dismissOnAction: Boolean,
        cancelable: Boolean,
    ): Dialog {
        var dialog: Dialog? = null
        val window = MiuixDialogWindow(activity, cancelable) {
            MessageContent(
                title = title,
                message = message,
                positive = positive,
                onPositive = {
                    onPositive?.run()
                    if (dismissOnAction) dialog?.dismiss()
                },
                negative = negative,
                onNegative = {
                    onNegative?.run()
                    if (dismissOnAction) dialog?.dismiss()
                },
                positiveIsError = positiveIsError,
            )
        }
        dialog = window
        window.show()
        return window
    }

    /** Message dialog with one extra small clickable line below the message. */
    /** A simple list of tappable options. */
    @JvmStatic
    fun showOptionList(
        activity: Activity,
        title: String?,
        subtitle: String?,
        options: Array<String>,
        onSelected: OnOptionSelected,
        cancelable: Boolean,
    ): Dialog {
        var dialog: Dialog? = null
        val window = MiuixDialogWindow(activity, cancelable) {
            OptionListContent(
                title = title,
                subtitle = subtitle,
                options = options,
                onSelected = { index ->
                    dialog?.dismiss()
                    onSelected.onSelected(index)
                },
                onDismiss = { dialog?.dismiss() },
            )
        }
        dialog = window
        window.show()
        return window
    }

    @JvmStatic
    fun showMessageWithFooter(
        activity: Activity,
        title: String?,
        message: String,
        footer: String?,
        onFooter: Runnable?,
        positive: String?,
        onPositive: Runnable?,
        negative: String?,
        onNegative: Runnable?,
        positiveIsError: Boolean,
        dismissOnAction: Boolean,
        cancelable: Boolean,
    ): Dialog {
        var dialog: Dialog? = null
        val window = MiuixDialogWindow(activity, cancelable) {
            MessageContent(
                title = title,
                message = message,
                positive = positive,
                onPositive = {
                    onPositive?.run()
                    if (dismissOnAction) dialog?.dismiss()
                },
                negative = negative,
                onNegative = {
                    onNegative?.run()
                    if (dismissOnAction) dialog?.dismiss()
                },
                positiveIsError = positiveIsError,
                footer = footer,
                onFooter = { onFooter?.run() },
            )
        }
        dialog = window
        window.show()
        return window
    }

    @JvmStatic
    fun showWarningMessage(
        activity: Activity,
        title: String?,
        message: String,
        positive: String?,
        onPositive: Runnable?,
        negative: String?,
        onNegative: Runnable?,
    ): Dialog {
        var dialog: Dialog? = null
        val window = MiuixDialogWindow(activity, true) {
            MessageContent(
                title = title,
                message = message,
                positive = positive,
                onPositive = {
                    onPositive?.run()
                    dialog?.dismiss()
                },
                negative = negative,
                onNegative = {
                    onNegative?.run()
                    dialog?.dismiss()
                },
                positiveIsError = true,
                messageIsError = true,
            )
        }
        dialog = window
        window.show()
        return window
    }

    @JvmStatic
    fun showEasterEgg(activity: Activity, image: Drawable): Dialog {
        var dialog: Dialog? = null
        val window = MiuixDialogWindow(activity, true) {
            EasterEggContent(image = image, onClose = { dialog?.dismiss() })
        }
        dialog = window
        window.show()
        return window
    }
}

private class MiuixDialogWindow(
    activity: Activity,
    cancelable: Boolean,
    content: @Composable () -> Unit,
) : Dialog(activity) {

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setCancelable(cancelable)
        setCanceledOnTouchOutside(cancelable)

        val compose = ComposeView(activity)
        // A Dialog's ComposeView is a separate window from the Activity's
        // decor, so it does not inherit these owners from the view tree.
        (activity as? LifecycleOwner)?.let { compose.setViewTreeLifecycleOwner(it) }
        (activity as? SavedStateRegistryOwner)?.let {
            compose.setViewTreeSavedStateRegistryOwner(it)
        }
        setContentView(compose)
        compose.setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MiuixTheme(colors = colors) {
                content()
            }
        }

        window?.let { window ->
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setGravity(Gravity.CENTER)
            val lp = window.attributes
            lp.dimAmount = 0.42f
            window.attributes = lp
            window.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
    }
}

@Composable
private fun DialogCard(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth().padding(24.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            insideMargin = PaddingValues(20.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun MessageContent(
    title: String?,
    message: String,
    positive: String?,
    onPositive: () -> Unit,
    negative: String?,
    onNegative: () -> Unit,
    positiveIsError: Boolean,
    messageIsError: Boolean = false,
    footer: String? = null,
    onFooter: (() -> Unit)? = null,
) {
    val maxBodyHeight = (LocalConfiguration.current.screenHeightDp * 0.42f).dp
    DialogCard {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.title3,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(12.dp))
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxBodyHeight)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = message,
                style = MiuixTheme.textStyles.body2,
                color = if (messageIsError) {
                    MiuixTheme.colorScheme.error
                } else {
                    MiuixTheme.colorScheme.onBackgroundVariant
                },
            )
        }
        if (!footer.isNullOrBlank() && onFooter != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = footer,
                style = MiuixTheme.textStyles.body2,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier.clickable { onFooter() },
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!negative.isNullOrBlank()) {
                TextButton(
                    text = negative,
                    onClick = onNegative,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColors(
                        color = androidx.compose.ui.graphics.Color.Transparent,
                        disabledColor = androidx.compose.ui.graphics.Color.Transparent,
                        textColor = MiuixTheme.colorScheme.primary,
                        disabledTextColor = MiuixTheme.colorScheme.disabledPrimaryButton,
                    ),
                )
            }
            if (!positive.isNullOrBlank()) {
                Button(
                    onClick = onPositive,
                    modifier = Modifier.weight(1f),
                    colors = if (positiveIsError) {
                        ButtonDefaults.buttonColorsPrimary(
                            color = MiuixTheme.colorScheme.error,
                            contentColor = MiuixTheme.colorScheme.onError,
                        )
                    } else {
                        ButtonDefaults.buttonColorsPrimary()
                    },
                ) {
                    Text(text = positive)
                }
            }
        }
    }
}

@Composable
private fun OptionListContent(
    title: String?,
    subtitle: String?,
    options: Array<String>,
    onSelected: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    DialogCard {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.title3,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MiuixTheme.textStyles.body2,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onBackgroundVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
        options.forEachIndexed { index, option ->
            Text(
                text = option,
                style = MiuixTheme.textStyles.body2,
                fontSize = 16.sp,
                color = MiuixTheme.colorScheme.onBackground,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelected(index) }
                    .padding(vertical = 12.dp),
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        TextButton(
            text = "取消",
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.textButtonColors(
                color = androidx.compose.ui.graphics.Color.Transparent,
                disabledColor = androidx.compose.ui.graphics.Color.Transparent,
                textColor = MiuixTheme.colorScheme.primary,
                disabledTextColor = MiuixTheme.colorScheme.disabledPrimaryButton,
            ),
        )
    }
}

@Composable
private fun EasterEggContent(image: Drawable, onClose: () -> Unit) {
    DialogCard {
        AndroidView(
            factory = { context ->
                ImageView(context).apply {
                    adjustViewBounds = true
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setImageDrawable(image)
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = onClose,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(),
        ) {
            Text(text = "好")
        }
    }
}
