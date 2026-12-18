package libri.droid.host

import platform.UIKit.UIViewController
import platform.UIKit.addChildViewController
import platform.UIKit.didMoveToParentViewController

/**
 * The controller [DroidViewController] returns: its view is the [A11yRootView] (the accessibility container VoiceOver
 * reads the droid views from, with the edge-swipe back on it), and the Compose controller is its child, filling it.
 */
internal class DroidRootController(private val rootView: A11yRootView, private val compose: UIViewController) : UIViewController(nibName = null, bundle = null) {
    init {
        view = rootView
        addChildViewController(compose)
        rootView.addSubview(compose.view)
        compose.didMoveToParentViewController(this)
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        compose.view.setFrame(rootView.bounds)
    }
}
