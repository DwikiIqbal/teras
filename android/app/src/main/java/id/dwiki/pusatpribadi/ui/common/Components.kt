package id.dwiki.pusatpribadi.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import id.dwiki.pusatpribadi.R
import id.dwiki.pusatpribadi.ui.theme.LocalUiStyle
import id.dwiki.pusatpribadi.ui.theme.PusatColors
import id.dwiki.pusatpribadi.ui.theme.UiStyle

/** Teras arch-and-stairs brand mark. */
@Composable
fun TerasLogo(
    modifier: Modifier = Modifier,
    tint: Color = PusatColors.orangeMain,
    contentDescription: String? = "Logo Teras",
) {
    Icon(
        painter = painterResource(id = R.drawable.ic_teras_logo),
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier,
    )
}

/** White card, radius 28, padding 22 (DESIGN.md). */
@Composable
fun PusatCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val isSiluet = LocalUiStyle.current == UiStyle.Siluet
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier
            .fillMaxWidth()
            .background(PusatColors.bgSurface, shape)
            .then(if (isSiluet) Modifier.border(1.dp, PusatColors.lineSoft, shape) else Modifier)
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
fun CardTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = PusatColors.textInk)
}

@Composable
fun BodyText(text: String, muted: Boolean = true) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = if (muted) PusatColors.textMuted else PusatColors.textInk)
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = PusatColors.orangeDeep,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = PusatColors.orangeDeep),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
fun PusatTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String = "",
    secret: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = PusatColors.orangeDeep,
            unfocusedBorderColor = PusatColors.lineSoft,
            focusedLabelColor = PusatColors.orangeDeep,
            unfocusedLabelColor = PusatColors.textMuted,
            focusedTextColor = PusatColors.textInk,
            unfocusedTextColor = PusatColors.textInk,
            focusedPlaceholderColor = PusatColors.textMuted,
            unfocusedPlaceholderColor = PusatColors.textMuted,
            cursorColor = PusatColors.orangeDeep,
        ),
    )
}
