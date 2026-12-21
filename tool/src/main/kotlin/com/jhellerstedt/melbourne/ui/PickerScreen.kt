package com.jhellerstedt.melbourne.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import com.thelightphone.lp3Keyboard.ui.LayoutOptions
import com.thelightphone.lp3Keyboard.ui.viewmodel.EnQwertyLp3KeyboardViewModel
import com.thelightphone.lp3Keyboard.ui.viewmodel.TextFieldKeyboardCallback
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.rememberKeyboardOptions
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightScrollView
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.keyboard.LightEmbeddedLp3Keyboard
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class PickerViewModel(
    val items: List<PickerItem>,
) : LightViewModel<String>() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    fun setQuery(value: String) {
        _query.value = value
    }
}

class PickerScreen(
    sealedActivity: SealedLightActivity,
    private val title: String,
    private val items: List<PickerItem>,
) : LightScreen<String, PickerViewModel>(sealedActivity) {

    override val viewModelClass: Class<PickerViewModel>
        get() = PickerViewModel::class.java

    override fun createViewModel(): PickerViewModel = PickerViewModel(items)

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val query by viewModel.query.collectAsState()
        val guesses = remember(query, items) { bestGuesses(items, query) }
        val textState = rememberTextFieldState()
        val keyboardOptions = rememberKeyboardOptions()
        val keyboardCallback = remember(textState) {
            TextFieldKeyboardCallback(
                state = textState,
                singleLine = true,
                onReturn = {},
                onHaptic = {},
            )
        }
        val keyboardViewModel = remember(keyboardCallback, keyboardOptions) {
            EnQwertyLp3KeyboardViewModel<Unit>(
                keyboardCallback,
                keyboardOptionsFlow = keyboardOptions,
                optionsForLayout = { layout -> LayoutOptions(!layout.isRootLayout) },
            )
        }

        LaunchedEffect(textState) {
            snapshotFlow { textState.text.toString() }.collect { viewModel.setQuery(it) }
        }

        LightTheme(colors = themeColors) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background),
            ) {
                LightTopBar(
                    leftButton = LightBarButton.LightIcon(
                        icon = LightIcons.BACK,
                        onClick = { goBack() },
                    ),
                    center = LightTopBarCenter.Text(title),
                    modifier = Modifier.padding(bottom = 0.5f.gridUnitsAsDp()),
                )
                LightText(
                    text = query.ifBlank { "Search" },
                    variant = LightTextVariant.Heading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 1f.gridUnitsAsDp(), vertical = 0.4f.gridUnitsAsDp()),
                )
                LightScrollView(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 1f.gridUnitsAsDp()),
                ) {
                    LightText(
                        text = "None",
                        variant = LightTextVariant.Copy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .lightClickable { goBack("") }
                            .padding(vertical = 0.6f.gridUnitsAsDp()),
                    )
                    guesses.forEach { item ->
                        LightText(
                            text = item.label,
                            variant = LightTextVariant.Copy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .lightClickable { goBack(item.id) }
                                .padding(vertical = 0.6f.gridUnitsAsDp()),
                        )
                    }
                }
                LightEmbeddedLp3Keyboard(viewModel = keyboardViewModel)
            }
        }
    }
}
