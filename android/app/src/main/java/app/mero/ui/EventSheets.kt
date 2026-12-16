package app.mero.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mero.ui.theme.MeroTheme
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

abstract class MeroBottomSheetDialogFragment : BottomSheetDialogFragment() {
    override fun onStart() {
        super.onStart()
        val bottomSheet = dialog?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        val height = if (android.os.Build.VERSION.SDK_INT >= 30) {
            requireActivity().windowManager.currentWindowMetrics.bounds.height()
        } else {
            resources.displayMetrics.heightPixels
        }
        val portrait = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
        bottomSheet.background = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
        bottomSheet.layoutParams.height = (height * 0.92).toInt()
        bottomSheet.requestLayout()
        BottomSheetBehavior.from(bottomSheet).apply {
            peekHeight = (height * if (portrait) 0.32 else 0.5).toInt()
            isFitToContents = false
            expandedOffset = (height * 0.08).toInt()
            isDraggable = true
            state = BottomSheetBehavior.STATE_COLLAPSED
        }
    }

    protected fun composeContent() = ComposeView(requireContext()).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
    }
}

class EventBottomSheetDialogFragment : MeroBottomSheetDialogFragment() {
    private val viewModel by lazy { ViewModelProvider(requireActivity())[MeroViewModel::class.java] }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        composeContent().apply {
            setContent {
                MeroTheme {
                    val state by viewModel.state.collectAsStateWithLifecycle()
                    val event = (state.events + state.joinedEvents + state.favoriteEvents).firstOrNull {
                        it.id == requireArguments().getString(EVENT_ID)
                    }
                    if (event != null) EventDetails(event, state, viewModel)
                    LaunchedEffect(state.activeChatEventId) {
                        if (state.activeChatEventId != null) dismissAllowingStateLoss()
                    }
                }
            }
        }

    override fun onDismiss(dialog: android.content.DialogInterface) {
        viewModel.selectEvent(null)
        viewModel.clearError()
        super.onDismiss(dialog)
    }

    companion object {
        private const val EVENT_ID = "event_id"
        private const val TAG = "event_details"

        fun show(activity: FragmentActivity, eventId: String) {
            if (activity.supportFragmentManager.findFragmentByTag(TAG) != null) return
            EventBottomSheetDialogFragment().apply {
                arguments = Bundle().apply { putString(EVENT_ID, eventId) }
            }.show(activity.supportFragmentManager, TAG)
        }

        fun dismiss(activity: FragmentActivity) {
            (activity.supportFragmentManager.findFragmentByTag(TAG) as? BottomSheetDialogFragment)?.dismissAllowingStateLoss()
        }
    }
}

class EventListBottomSheetDialogFragment : MeroBottomSheetDialogFragment() {
    private val viewModel by lazy { ViewModelProvider(requireActivity())[MeroViewModel::class.java] }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        composeContent().apply {
            setContent {
                MeroTheme {
                    val state by viewModel.state.collectAsStateWithLifecycle()
                    val ids = requireArguments().getStringArrayList(EVENT_IDS).orEmpty()
                    val available = state.events + state.joinedEvents + state.favoriteEvents
                    val events = ids.mapNotNull { id -> available.firstOrNull { it.id == id } }
                    EventListScreen(
                        title = "События в этой точке",
                        events = events,
                        emptyText = "События больше не доступны.",
                        onSelect = { event ->
                            dismissAllowingStateLoss()
                            viewModel.selectEvent(event)
                        },
                        location = state.userLocation,
                    )
                }
            }
        }

    companion object {
        private const val EVENT_IDS = "event_ids"
        private const val TAG = "event_group"

        fun show(activity: FragmentActivity, eventIds: List<String>) {
            if (activity.supportFragmentManager.findFragmentByTag(TAG) != null) return
            EventListBottomSheetDialogFragment().apply {
                arguments = Bundle().apply { putStringArrayList(EVENT_IDS, ArrayList(eventIds)) }
            }.show(activity.supportFragmentManager, TAG)
        }
    }
}
