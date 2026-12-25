package app.trosic.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.trosic.R

/** Branded, non-spinning loading mark shared by app startup and in-app loading states. */
@Composable
internal fun TrosicLoadingLogo(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    description: String = "Loading Trosic",
) {
    Image(
        painter = painterResource(R.drawable.trosic_brand_icon),
        contentDescription = description,
        modifier = modifier.size(size),
    )
}
