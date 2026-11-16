package io.github.offlineglass.hook.adapters.bilibili

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.offlineglass.hook.MeloXModuleContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * A Compose window inside Bilibili's ordinary Activity/Dialogs. No host Compose
 * classes, listeners or lifecycle are replaced; all resources come from the module.
 */
internal class BilibiliThemeSketchHost(activity: Activity) {
    private class Owner : LifecycleOwner, SavedStateRegistryOwner {
        val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

        init {
            saved.performAttach()
            saved.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }
    }

    private val owner = Owner()
    private val scope = CoroutineScope(AndroidUiDispatcher.Main + SupervisorJob())
    private val recomposer = Recomposer(scope.coroutineContext)
    val view = ComposeView(MeloXModuleContext.create(activity)).apply {
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        setParentCompositionContext(recomposer)
    }
    private var released = false

    fun setContent(content: @Composable () -> Unit) {
        check(!released)
        view.setContent(content)
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
    }

    fun release() {
        if (released) return
        released = true
        view.disposeComposition()
        owner.registry.currentState = Lifecycle.State.DESTROYED
        recomposer.cancel()
        scope.cancel()
    }
}
