package com.smartnutrition.app.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.lifecycle.viewmodel.compose.viewModel
import com.smartnutrition.data.remote.ServerUser
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.feature.advisor.AdvisorChatViewModel
import com.smartnutrition.feature.advisor.AdvisorScreen
import com.smartnutrition.feature.advisor.AdvisorStar
import com.smartnutrition.feature.catalog.AddProductScreen
import com.smartnutrition.feature.catalog.CatalogScreen
import com.smartnutrition.feature.diary.DiaryScreen
import com.smartnutrition.feature.history.HistoryScreen
import com.smartnutrition.feature.product.ProductScreen
import com.smartnutrition.feature.profile.ProfileScreen
import com.smartnutrition.feature.recipes.RecipesScreen
import com.smartnutrition.feature.scale.ScaleScreen
import com.smartnutrition.feature.scanner.ScannerScreen
import java.time.LocalDate

private data class BottomDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
)

@Composable
fun AppNavHost(
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    currentUser: ServerUser,
    onLogout: () -> Unit
) {
    val navController = rememberNavController()

    // Scope volatile advisor state to the authenticated session, not a destination.
    val advisorSession = runCatching { NutritionApi.requireCatalogSession(currentUser.id) }.getOrNull()
    val advisorSessionKey = advisorSession?.let { System.identityHashCode(it).toString() } ?: "inactive"
    val chatViewModel: AdvisorChatViewModel =
        viewModel(key = "advisor-chat-${currentUser.id}-$advisorSessionKey")

    var diaryDate by rememberSaveable {
        mutableStateOf(LocalDate.now().toString())
    }

    var diaryMeal by rememberSaveable {
        mutableStateOf("Сніданок")
    }

    var scannerMode by rememberSaveable {
        mutableStateOf("Штрихкод")
    }

    var catalogRevision by rememberSaveable {
        mutableStateOf(0)
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val bottomDestinations = listOf(
        BottomDestination(
            Destinations.DIARY,
            "Щоденник",
            Icons.Outlined.Book
        ),
        BottomDestination(
            Destinations.CATALOG,
            "Каталог",
            Icons.Outlined.Category
        ),
        BottomDestination(
            Destinations.ADVISOR,
            "ШІ-Порадник",
            AdvisorStar
        ),
        BottomDestination(
            Destinations.PROFILE,
            "Профіль",
            Icons.Outlined.Person
        )
    )

    val showBottomBar = bottomDestinations.any {
        it.route == currentRoute
    }

    // SmartNutrition navigation colors.
    val navigationBackground = if (isDarkTheme) {
        Color(0xFF1F2937)
    } else {
        Color(0xFFF4F6F8)
    }

    val selectedColor = if (isDarkTheme) {
        Color(0xFF34D399)
    } else {
        Color(0xFF047857)
    }

    val unselectedColor = if (isDarkTheme) {
        Color(0xFF9CA3AF)
    } else {
        Color(0xFF64748B)
    }

    val indicatorColor = if (isDarkTheme) {
        Color(0xFF16483E)
    } else {
        Color(0xFFD1FAE5)
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = navigationBackground,
                    contentColor = unselectedColor,
                    tonalElevation = 0.dp
                ) {
                    bottomDestinations.forEach { destination ->
                        NavigationBarItem(
                            selected = currentRoute == destination.route,
                            onClick = {
                                if (destination.route == Destinations.CATALOG) {
                                    diaryMeal = "Сніданок"
                                }

                                navController.navigate(destination.route) {
                                    popUpTo(Destinations.DIARY) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                Icon(
                                    imageVector = destination.icon,
                                    contentDescription = null
                                )
                            },
                            label = {
                                Text(destination.label)
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = selectedColor,
                                selectedTextColor = selectedColor,
                                indicatorColor = indicatorColor,
                                unselectedIconColor = unselectedColor,
                                unselectedTextColor = unselectedColor
                            )
                        )
                    }
                }
            }
        }
    ) { paddingValues ->
        NavHost(
            navController = navController,
            startDestination = Destinations.DIARY,
            modifier = Modifier.padding(paddingValues)
        ) {
            composable(Destinations.DIARY) {
                DiaryScreen(
                    ownerId = currentUser.id,
                    date = diaryDate,
                    onDateChange = {
                        diaryDate = it
                    },
                    onAddMeal = { meal ->
                        diaryMeal = meal
                        navController.navigate(Destinations.CATALOG)
                    },
                    onNavigate = { route ->
                        navController.navigate(route)
                    }
                )
            }

            composable(Destinations.CATALOG) {
                CatalogScreen(
                    ownerId = currentUser.id,
                    refreshRevision = catalogRevision,
                    onProductSelected = { id ->
                        navController.navigate(
                            Destinations.productDetail(id)
                        )
                    },
                    onAddProduct = {
                        navController.navigate(Destinations.ADD_PRODUCT)
                    },
                    onScanBarcode = {
                        scannerMode = "Штрихкод"
                        navController.navigate(Destinations.SCANNER)
                    },
                    onScanLabel = {
                        scannerMode = "Етикетка"
                        navController.navigate(Destinations.SCANNER)
                    }
                )
            }

            composable(
                route = Destinations.MEASUREMENT_CATALOG,
                arguments = listOf(
                    navArgument("measurementId") { type = NavType.StringType },
                    navArgument("measurementGrams") { type = NavType.StringType },
                    navArgument("measurementSource") { type = NavType.StringType }
                )
            ) { entry ->
                val measurement = SelectedScaleMeasurement.parse(
                    entry.arguments?.getString("measurementId"),
                    entry.arguments?.getString("measurementGrams")?.toDoubleOrNull(),
                    entry.arguments?.getString("measurementSource")
                )
                if (measurement == null) {
                    Text("Некоректне зважування")
                } else {
                    CatalogScreen(
                        ownerId = currentUser.id,
                        refreshRevision = catalogRevision,
                        onProductSelected = { id ->
                            navController.navigate(Destinations.productDetail(id, measurement)) {
                                launchSingleTop = true
                            }
                        },
                        onAddProduct = {},
                        onScanBarcode = {},
                        onScanLabel = {},
                        onPickerBack = { navController.popBackStack() }
                    )
                }
            }

            composable(Destinations.ADD_PRODUCT) {
                AddProductScreen(
                    onBack = {
                        navController.popBackStack()
                    },
                    onSaved = {
                        catalogRevision++
                        navController.popBackStack()
                    }
                )
            }

            composable(
                route = Destinations.PRODUCT_DETAIL,
                arguments = listOf(
                    navArgument("productId") {
                        type = NavType.StringType
                    },
                    navArgument("measurementId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("measurementGrams") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("measurementSource") { type = NavType.StringType; nullable = true; defaultValue = null }
                )
            ) { entry ->
                val measurementId = entry.arguments?.getString("measurementId")
                val measurement = SelectedScaleMeasurement.parse(
                    measurementId,
                    entry.arguments?.getString("measurementGrams")?.toDoubleOrNull(),
                    entry.arguments?.getString("measurementSource")
                )
                if (measurementId != null && measurement == null) {
                    Text("Некоректне зважування")
                    return@composable
                }
                ProductScreen(
                    measurement = measurement,
                    ownerId = currentUser.id,
                    productId = entry.arguments
                        ?.getString("productId")
                        .orEmpty(),
                    diaryDate = diaryDate,
                    initialMeal = diaryMeal,
                    onBack = {
                        navController.popBackStack()
                    },
                    onProductChanged = {
                        catalogRevision++
                    },
                    onDeleted = {
                        catalogRevision++

                        if (!navController.popBackStack(
                                Destinations.CATALOG,
                                inclusive = false
                            )
                        ) {
                            navController.navigate(Destinations.CATALOG) {
                                popUpTo(Destinations.DIARY) {
                                    inclusive = false
                                }
                                launchSingleTop = true
                            }
                        }
                    },
                    onAdded = {
                        navController.navigate(Destinations.DIARY) {
                            popUpTo(Destinations.DIARY) {
                                inclusive = false
                            }
                            launchSingleTop = true
                        }
                    }
                )
            }

            composable(Destinations.SCALE) {
                ScaleScreen(
                    ownerId = currentUser.id,
                    onMeasurementSelected = { measurement ->
                        navController.navigate(Destinations.measurementCatalog(measurement)) {
                            launchSingleTop = true
                        }
                    },
                    onBack = {
                        navController.popBackStack()
                    }
                )
            }

            composable(Destinations.SCANNER) {
                ScannerScreen(
                    onBack = {
                        navController.popBackStack()
                    },
                    onSearchManually = {
                        navController.navigate(Destinations.CATALOG)
                    },
                    onProductFound = { id ->
                        navController.navigate(
                            Destinations.productDetail(id)
                        )
                    },
                    initialMode = scannerMode
                )
            }

            composable(Destinations.ADVISOR) {
                AdvisorScreen(
                    onOpenRecipes = {
                        navController.navigate(Destinations.RECIPES)
                    },
                    onOpenScale = {
                        navController.navigate(Destinations.SCALE)
                    },
                    chat = chatViewModel,
                    ownerId = currentUser.id
                )
            }

            composable(Destinations.RECIPES) {
                RecipesScreen(
                    diaryDate = diaryDate,
                    onBack = {
                        navController.popBackStack()
                    },
                    onOpenScale = {
                        navController.navigate(Destinations.SCALE)
                    }
                )
            }

            composable(Destinations.HISTORY) {
                HistoryScreen(
                    onBack = {
                        navController.popBackStack()
                    }
                )
            }

            composable(Destinations.PROFILE) {
                ProfileScreen(
                    isDarkTheme = isDarkTheme,
                    onToggleTheme = onToggleTheme,
                    onOpenHistory = {
                        navController.navigate(Destinations.HISTORY)
                    },
                    currentUser = currentUser,
                    onLogout = {
                        chatViewModel.reset()
                        onLogout()
                    }
                )
            }
        }
    }
}
