/*
 *  Copyright 2026 SGSS Video Player Contributors
 *
 *  Maintained by Walusimbi Leon (SGSS) on $today.date.
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *   See the License for the specific language governing permissions and
 *   limitations under the License.
 */

package com.zs.audiofy.about

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.zs.audiofy.common.AppConfig
import com.zs.audiofy.common.IAP_BUY_ME_COFFEE
import com.zs.audiofy.common.Res
import com.zs.audiofy.common.Route
import com.zs.audiofy.common.gap_small
import com.zs.audiofy.common.compose.FloatingLargeTopAppBar
import com.zs.audiofy.common.compose.LocalNavController
import com.zs.audiofy.common.compose.LocalSystemFacade
import com.zs.audiofy.common.compose.background
import com.zs.audiofy.common.compose.fadingEdge2
import com.zs.audiofy.common.compose.rememberAcrylicSurface
import com.zs.audiofy.common.compose.source
import com.zs.audiofy.common.vectorResource
import com.zs.audiofy.common.dancing_script
import com.zs.compose.foundation.shapes.SquircleShape
import com.zs.compose.foundation.textArrayResource
import com.zs.compose.foundation.textResource
import com.zs.compose.theme.AppTheme
import com.zs.compose.theme.BaseListItem
import com.zs.compose.theme.Button
import com.zs.compose.theme.ButtonDefaults
import com.zs.compose.theme.FilledTonalButton
import com.zs.compose.theme.Icon
import com.zs.compose.theme.IconButton
import com.zs.compose.theme.LocalWindowSize
import com.zs.compose.theme.Surface
import com.zs.compose.theme.WindowSize.Category
import com.zs.compose.theme.adaptive.HorizontalTwoPaneStrategy
import com.zs.compose.theme.adaptive.SinglePaneStrategy
import com.zs.compose.theme.adaptive.TwoPane
import com.zs.compose.theme.adaptive.content
import com.zs.compose.theme.appbar.AppBarDefaults
import com.zs.compose.theme.text.Header
import com.zs.compose.theme.text.Label
import com.zs.compose.theme.text.Text
import com.zs.core.BuildConfig
import com.zs.core.billing.Paymaster
import androidx.compose.foundation.layout.PaddingValues as Padding
import androidx.compose.foundation.layout.WindowInsetsSides as WIS


// Represents route to pref screen.
object RouteAboutUs : Route

// Used to style individual items within a preference section.
private val TileShape = RoundedCornerShape(24.dp)

/**
 * Represents an app with its title, image URL, and Play Store URL.
 *
 * @property first The title of theapp.
 * @property second The URL of the app's image.
 * @property third The URL of the app's Play Store page.
 */
private typealias SgssLink = Triple<String, String, android.content.Intent>
private val SgssLinksList = listOf(
    SgssLink("Donate to SGSS", "https://donate-to-sgss.pages.dev/", Res.app.intent_donate),
    SgssLink("Amazon Author Page", "https://www.amazon.com/author/walusimbileon", Res.app.intent_amazon),
    SgssLink("GitHub", "https://www.github.com/Walusimbi-Leon", Res.app.intent_github),
    SgssLink("LinkedIn", "https://www.linkedin.com/in/walusimbileon", Res.app.intent_linkedin),
    SgssLink("SGSS on LinkedIn", "https://www.linkedin.com/company/sgss-org", Res.app.intent_sgss_linkedin),
    SgssLink("Join the community on Discord", "https://discord.gg/sRdgEJmDwp", Res.app.intent_telegram),
    SgssLink("Email", "walusimbileon2@gmail.com", Res.app.intent_email),
)


@Composable
fun Release(
    info: CharSequence,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = TileShape,
        color = AppTheme.colors.background(1.dp),
        modifier = modifier
            .padding(top = Res.space.normal)
            .fillMaxWidth()
    ) {
        Text(
            info,
            style = AppTheme.typography.body2,
            modifier = Modifier.padding(Res.space.medium)
        )
    }
}

@Composable
private fun Sponsor(modifier: Modifier = Modifier) {
    BaseListItem(
        modifier = modifier
            .offset(y = -Res.space.normal)
            .background(AppTheme.colors.background(1.dp), TileShape),
        centerAlign = true,
        contentColor = AppTheme.colors.onBackground,
        // App name.
        overline = {
            Text(
                text = textResource(Res.string.app_name),
                style = AppTheme.typography.display3,
                fontWeight = FontWeight.Bold,
                fontFamily = Res.font.dancing_script,
                color = AppTheme.colors.onBackground
            )
        },
        // Build version info.
        heading = {
            Text(
                text = textResource(Res.string.version_info_s, Res.config.VERSION_NAME),
                style = AppTheme.typography.label3,
                fontWeight = FontWeight.Normal
            )
        },
        // app icon
        leading = {
            Surface(
                color = Color.Black,
                shape = SquircleShape(0.7f),
                modifier = Modifier.size(64.dp),
                content = {
                    Icon(
                        painter = painterResource(id = Res.drawable.ic_sgss_logo),
                        contentDescription = null,
                        tint = Color.Unspecified
                    )
                }
            )
        },
        // RateUs + Donate to SGSS Button.
        footer = {
            Row(
                modifier = Modifier.padding(top = Res.space.normal),
                horizontalArrangement = Arrangement.spacedBy(Res.space.normal),
                verticalAlignment = Alignment.CenterVertically,
                content = {
                    val facade = LocalSystemFacade.current

                    // RateUs
                    FilledTonalButton(
                        textResource(Res.string.star_and_review),
                        icon = vectorResource(Res.drawable.ic_rate_review_outline),
                        onClick = {
                            when (BuildConfig.FLAVOR){
                                BuildConfig.FLAVOR_COMMUNITY -> facade.launch(Res.app.intent_github)
                                else -> facade.launchAppStore()
                            }
                        },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            backgroundColor = AppTheme.colors.background(
                                4.dp
                            )
                        )
                    )
                    // Donate to SGSS
                    Button(
                        "Donate to SGSS",
                        icon = vectorResource(Res.drawable.ic_hotel_class_outline),
                        onClick = { facade.launch(Res.app.intent_donate) },
                    )
                }
            )
        }
    )
}

@Composable
fun AboutUs() {
    // Retrieve the current window size
    val (width, _) = LocalWindowSize.current
    // Determine the two-pane strategy based on window width range
    // when in mobile portrait; we don't show second pane;
    val strategy = when {
        // TODO  -Replace with OnePane Strategy when updating TwoPane Layout.
        width < Category.Medium -> SinglePaneStrategy
        else -> HorizontalTwoPaneStrategy(0.5f) // Use horizontal layout with 50% split for large screens
    }
    // obtain the padding of BottomNavBar/NavRail
    val inAppNavBarInsets = WindowInsets.content
    val surface = rememberAcrylicSurface()
    val topAppBarScrollBehavior = AppBarDefaults.exitUntilCollapsedScrollBehavior()
    val colors = AppTheme.colors

    // TwoPane(
    TwoPane(
        strategy = strategy,
        secondary = {
            // this will not be called when in single pane mode
            // this is just for decoration
            if (strategy is SinglePaneStrategy) return@TwoPane
            Spacer(Modifier.width(300.dp))
        },
        topBar = {
            FloatingLargeTopAppBar(
                title = {
                    Text(
                        text = textResource(id = Res.string.scr_about_us_title),
                        fontWeight = FontWeight.Light,
                        maxLines = 2,
                        lineHeight = 23.sp,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                scrollBehavior = topAppBarScrollBehavior,
                background = colors.background(surface),
                insets = WindowInsets.systemBars.only(WIS.Top),
                navigationIcon = {
                    val navController = LocalNavController.current
                    IconButton(
                        icon = vectorResource(Res.drawable.ic_reply_all_outline),
                        contentDescription = null,
                        onClick = navController::navigateUp
                    )
                },
                actions = {
                    val facade = LocalSystemFacade.current
                    // Star on Github
                    IconButton(
                        icon = vectorResource(Res.drawable.ic_data_object_filled),
                        contentDescription = null,
                        onClick = { facade.launch(Res.app.intent_github) },
                    )
                    // Report Bugs on Github.
                    IconButton(
                        icon = vectorResource(Res.drawable.ic_bug_report_outline),
                        contentDescription = null,
                        onClick = { facade.launch(Res.app.intent_github_issues) },
                    )
                    // Join our telegram channel
                    IconButton(
                        icon = vectorResource(Res.drawable.ic_sms_outline),
                        contentDescription = null,
                        onClick = { facade.launch(Res.app.intent_telegram) },
                    )
                }
            )
        },
        primary = {
            val state = rememberLazyListState()
            val changelog = textArrayResource(Res.array.changelog)
            LazyColumn(
                state = state,
                // In immersive mode, add horizontal padding to prevent settings from touching the screen edges.
                // Immersive layouts typically have a bottom app bar, so extra padding improves aesthetics.
                // Non-immersive layouts only need vertical padding.
                contentPadding = Padding(
                    horizontal = if (strategy is SinglePaneStrategy) Res.space.large else Res.space.normal,
                    Res.space.normal
                ) + (WindowInsets.content.union(WindowInsets.systemBars)
                    .union(inAppNavBarInsets).only(
                        WindowInsetsSides.Vertical
                    )).asPaddingValues(),
                modifier = Modifier
                    .source(surface)
                    .nestedScroll(topAppBarScrollBehavior.nestedScrollConnection)
                    .fadingEdge2(length = 56.dp),
                content = {
                    // sponsor
                    item(contentType = "sponsor") {
                        Sponsor()
                    }
                    // SGSS & Developer Links
                    item(contentType = "header") {
                        Header(
                            "Connect & Support",
                            color = colors.accent,
                            drawDivider = true,
                            style = AppTheme.typography.title3,
                            contentPadding = Padding(vertical = Res.space.medium)
                        )
                    }

                    items(SgssLinksList, contentType = { "sgss_link" }) { link ->
                        val facade = LocalSystemFacade.current
                        BaseListItem(
                            heading = { Label(link.first, fontWeight = FontWeight.Medium) },
                            subheading = { Label(link.second, maxLines = 1) },
                            modifier = Modifier
                                .padding(top = Res.space.x_small)
                                .fillMaxWidth()
                                .clip(TileShape)
                                .background(AppTheme.colors.background(1.dp))
                                .clickable { facade.launch(link.third) }
                        )
                    }

                    // latest.
                    item("release2") {
                        Release(textResource(Res.string.release_notes))
                    }

                    // Changelog
                    item(contentType = "header") {
                        Header(
                            "Changelog",
                            color = colors.accent,
                            drawDivider = true,
                            style = AppTheme.typography.title3,
                            contentPadding = Padding(vertical = Res.space.medium)
                        )
                    }

                    items(changelog, contentType = {"release"}){item ->
                        Release(item, modifier = Modifier.padding(top = Res.space.normal))
                    }
                }
            )
        }
    )
}
