package libri.ios

import libri.app.RTable
import libri.droid.host.DroidViewController

fun MainViewController(): platform.UIKit.UIViewController {
    // The app's resource ids (libri.app.R, generated from res/) resolve through droid's Resources from here on.
    RTable.register()
    return DroidViewController { LibriBootstrap.activity() }
}
