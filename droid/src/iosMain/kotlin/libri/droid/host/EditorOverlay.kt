package libri.droid.host

import android.graphics.Typeface
import android.view.ViewTreeObserver
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.convert
import kotlinx.cinterop.useContents
import kotlinx.cinterop.value
import kotlinx.cinterop.usePinned
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFNumberCreate
import platform.CoreFoundation.kCFNumberIntType
import platform.CoreGraphics.CGRectMake
import platform.CoreText.CTFontCreateWithFontDescriptor
import platform.CoreText.CTFontDescriptorCreateCopyWithVariation
import platform.CoreText.CTFontManagerCreateFontDescriptorFromData
import platform.Foundation.CFBridgingRelease
import platform.Foundation.NSAttributedString
import platform.Foundation.create
import platform.Foundation.NSMakeRange
import platform.Foundation.NSRange
import platform.Foundation.NSSelectorFromString
import platform.UIKit.NSFontAttributeName
import platform.UIKit.NSForegroundColorAttributeName
import platform.UIKit.NSTextAlignmentCenter
import platform.UIKit.NSTextAlignmentLeft
import platform.UIKit.NSTextAlignmentRight
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UIControlContentVerticalAlignmentBottom
import platform.UIKit.UIControlContentVerticalAlignmentCenter
import platform.UIKit.UIControlContentVerticalAlignmentTop
import platform.UIKit.UIControlEventEditingChanged
import platform.UIKit.UIFont
import platform.UIKit.UIKeyboardType
import platform.UIKit.UIKeyboardTypeDecimalPad
import platform.UIKit.UIKeyboardTypeDefault
import platform.UIKit.UIKeyboardTypeEmailAddress
import platform.UIKit.UIKeyboardTypeNumberPad
import platform.UIKit.UIKeyboardTypePhonePad
import platform.UIKit.UIKeyboardTypeURL
import platform.UIKit.UIReturnKeyType
import platform.UIKit.UIScreen
import platform.UIKit.UITextAutocapitalizationType
import platform.UIKit.UITextAutocorrectionType
import platform.UIKit.UITextBorderStyle
import platform.UIKit.UITextSpellCheckingType
import platform.UIKit.UITextField
import platform.UIKit.UITextFieldDelegateProtocol
import platform.UIKit.UITextView
import platform.UIKit.UITextViewDelegateProtocol
import platform.UIKit.UIView
import platform.UIKit.UIWindow
import platform.UIKit.UIEdgeInsetsMake
import platform.UIKit.UIFontWeightBold
import platform.UIKit.UIFontWeightHeavy
import platform.UIKit.UIFontWeightLight
import platform.UIKit.UIFontWeightMedium
import platform.UIKit.UIFontWeightRegular
import platform.UIKit.UIFontWeightSemibold
import platform.UIKit.UIFontWeightThin
import platform.UIKit.UIFontWeightUltraLight
import platform.UIKit.UIFontWeightBlack
import platform.darwin.NSObject
import kotlin.math.max

/**
 * The keyboard and the text field behind an [EditText]: a real UITextField (single line) or UITextView (several lines)
 * laid over the EditText's content box inside the host's UIView while the keyboard is up. UIKit does the typing, the
 * cursor, selection, marked text and autocorrection; each change is read back as a diff and applied to the EditText's
 * Editable (so its InputFilters and TextWatchers run), and a change made to the Editable from the app is written to the
 * field. The EditText stops drawing its own text while the field is up and takes over again when it goes.
 *
 * One field at a time, as there is one keyboard. The keyboard's height reaches the window's insets through the host's
 * Compose `WindowInsets.ime` (UIKit's keyboard notifications), which the DroidHost already forwards.
 */
internal object EditorOverlay {
    /** The UIView the field is added to: the host's (set by DroidHost); tests set their own. Unset: the key window's root view. */
    var container: UIView? = null

    private var session: Session? = null

    val isActive: Boolean get() = session != null
    fun isShowing(e: EditText): Boolean = session?.edit === e
    /** The native control of the field that is up, for tests. */
    val nativeView: UIView? get() = session?.view

    /** What the field's editing-changed action does; a unit test has no UIApplication to dispatch UIControl actions, so it calls this. */
    internal fun nativeChanged() { session?.nativeEdited() }

    fun show(e: EditText): Boolean {
        if (!e.isAttachedToWindow) return false
        session?.let { if (it.edit === e) { it.focus(); return true } else close() }
        val root = container ?: keyWindowRoot() ?: return false
        val s = Session(e, root)
        session = s
        s.attach()
        e.invalidate()
        // First responder (and so the keyboard) needs the field in a window; the field is up either way.
        s.focus()
        return true
    }

    /** Takes the keyboard down (the EditText keeps the focus, as Android's does); false if none was up. */
    fun hide(): Boolean {
        if (session == null) return false
        close()
        return true
    }

    fun blur(e: EditText) { if (session?.edit === e) close() }
    fun editableChanged(e: EditText) { session?.takeIf { it.edit === e }?.pushFromEdit() }
    fun optionsChanged(e: EditText) { session?.takeIf { it.edit === e }?.configure() }

    private fun close() {
        val s = session ?: return
        session = null
        s.detach()
        s.edit.invalidate()
    }

    internal fun ended(s: Session) { if (session === s) close() }

    private fun keyWindowRoot(): UIView? {
        val app = UIApplication.sharedApplication
        val w = app.windows.firstOrNull { (it as? UIWindow)?.isKeyWindow() == true } as? UIWindow
        return w?.rootViewController?.view ?: w
    }

    // ------------------------------------------------------------------------------------------------ session

    internal class Session(val edit: EditText, private val root: UIView) {
        val multiline = !edit.isSingleLine
        private val field: UITextField? = if (multiline) null else UITextField(frame = CGRectMake(0.0, 0.0, 10.0, 10.0))
        private val area: UITextView? = if (multiline) UITextView(frame = CGRectMake(0.0, 0.0, 10.0, 10.0), textContainer = null) else null
        val view: UIView = (field ?: area)!!
        private var applying = false
        private var closing = false
        private var observer: ViewTreeObserver? = null
        private val follower = ViewTreeObserver.OnPreDrawListener { follow(); true }
        private val fieldDelegate = FieldDelegate(this)
        private val areaDelegate = AreaDelegate(this)
        private val changeTarget = ChangeTarget { nativeEdited() }

        fun attach() {
            if (field != null) {
                field.borderStyle = UITextBorderStyle.UITextBorderStyleNone
                field.delegate = fieldDelegate
                field.addTarget(changeTarget, NSSelectorFromString("changed"), UIControlEventEditingChanged)
            } else {
                area!!.delegate = areaDelegate
                area.textContainerInset = UIEdgeInsetsMake(0.0, 0.0, 0.0, 0.0)
                area.textContainer.lineFragmentPadding = 0.0
            }
            view.backgroundColor = UIColor.clearColor
            view.opaque = false
            configure()
            applying = true
            setNativeText(edit.text.toString())
            setNativeSelection(edit.selectionStart, edit.selectionEnd)
            applying = false
            root.addSubview(view)
            observer = edit.viewTreeObserver.also { it.addOnPreDrawListener(follower) }
            follow()
        }

        fun detach() {
            closing = true
            observer?.removeOnPreDrawListener(follower)
            observer = null
            view.resignFirstResponder()
            view.removeFromSuperview()
            field?.delegate = null
            area?.delegate = null
        }

        fun focus(): Boolean = view.becomeFirstResponder()

        /** Everything the native control takes from the EditText's current look and input options. */
        fun configure() {
            val scale = UIScreen.mainScreen.scale
            val font = nativeFont(edit.typeface, edit.textSize.toDouble() / scale)
            val color = uiColor(edit.currentTextColor)
            val align = when (android.view.Gravity.getAbsoluteGravity(edit.gravity, 0) and android.view.Gravity.HORIZONTAL_GRAVITY_MASK) {
                android.view.Gravity.RIGHT -> NSTextAlignmentRight
                0, android.view.Gravity.CENTER_HORIZONTAL -> NSTextAlignmentCenter
                else -> NSTextAlignmentLeft
            }
            val type = edit.inputType
            val cls = type and android.text.InputType.TYPE_MASK_CLASS
            val variation = type and android.text.InputType.TYPE_MASK_VARIATION
            val noSuggest = type and android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0
            val secure = cls == android.text.InputType.TYPE_CLASS_TEXT && (variation == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) ||
                cls == android.text.InputType.TYPE_CLASS_NUMBER && variation == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            val keyboard: UIKeyboardType = when {
                cls == android.text.InputType.TYPE_CLASS_NUMBER ->
                    if (type and android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL != 0) UIKeyboardTypeDecimalPad else UIKeyboardTypeNumberPad
                cls == android.text.InputType.TYPE_CLASS_PHONE -> UIKeyboardTypePhonePad
                variation == android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || variation == android.text.InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> UIKeyboardTypeEmailAddress
                variation == android.text.InputType.TYPE_TEXT_VARIATION_URI -> UIKeyboardTypeURL
                else -> UIKeyboardTypeDefault
            }
            val caps = when {
                type and android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0 -> UITextAutocapitalizationType.UITextAutocapitalizationTypeAllCharacters
                type and android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS != 0 -> UITextAutocapitalizationType.UITextAutocapitalizationTypeWords
                type and android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES != 0 -> UITextAutocapitalizationType.UITextAutocapitalizationTypeSentences
                else -> UITextAutocapitalizationType.UITextAutocapitalizationTypeNone
            }
            val returnKey = when (actionId()) {
                EditorInfo.IME_ACTION_SEARCH -> UIReturnKeyType.UIReturnKeySearch
                EditorInfo.IME_ACTION_DONE -> UIReturnKeyType.UIReturnKeyDone
                EditorInfo.IME_ACTION_GO -> UIReturnKeyType.UIReturnKeyGo
                EditorInfo.IME_ACTION_SEND -> UIReturnKeyType.UIReturnKeySend
                EditorInfo.IME_ACTION_NEXT -> UIReturnKeyType.UIReturnKeyNext
                else -> UIReturnKeyType.UIReturnKeyDefault
            }
            val vertical = when (edit.gravity and android.view.Gravity.VERTICAL_GRAVITY_MASK) {
                android.view.Gravity.TOP -> UIControlContentVerticalAlignmentTop
                android.view.Gravity.BOTTOM -> UIControlContentVerticalAlignmentBottom
                else -> UIControlContentVerticalAlignmentCenter
            }
            val f = field
            if (f != null) {
                f.font = font
                f.textColor = color
                f.tintColor = color
                f.textAlignment = align
                f.contentVerticalAlignment = vertical
                f.keyboardType = keyboard
                f.autocapitalizationType = caps
                f.autocorrectionType = if (noSuggest) UITextAutocorrectionType.UITextAutocorrectionTypeNo else UITextAutocorrectionType.UITextAutocorrectionTypeYes
                f.spellCheckingType = if (noSuggest) UITextSpellCheckingType.UITextSpellCheckingTypeNo else UITextSpellCheckingType.UITextSpellCheckingTypeYes
                f.secureTextEntry = secure
                f.returnKeyType = returnKey
                f.enablesReturnKeyAutomatically = false
                f.enabled = edit.isEnabled
                val hint = edit.hint?.toString()
                f.attributedPlaceholder = if (hint.isNullOrEmpty()) null else NSAttributedString.create(
                    string = hint,
                    attributes = mapOf<Any?, Any?>(NSForegroundColorAttributeName to uiColor(edit.currentHintTextColor), NSFontAttributeName to font),
                )
            }
            val a = area
            if (a != null) {
                a.font = font
                a.textColor = color
                a.tintColor = color
                a.textAlignment = align
                a.keyboardType = keyboard
                a.autocapitalizationType = caps
                a.autocorrectionType = if (noSuggest) UITextAutocorrectionType.UITextAutocorrectionTypeNo else UITextAutocorrectionType.UITextAutocorrectionTypeYes
                a.spellCheckingType = if (noSuggest) UITextSpellCheckingType.UITextSpellCheckingTypeNo else UITextSpellCheckingType.UITextSpellCheckingTypeYes
                a.secureTextEntry = secure
                a.returnKeyType = returnKey
                a.setEditable(edit.isEnabled)
            }
        }

        /** The EditText's action (Android: unspecified means Done on the last field). */
        fun actionId(): Int {
            val a = edit.imeOptions and ACTION_MASK
            return if (a == EditorInfo.IME_NULL) EditorInfo.IME_ACTION_DONE else a
        }

        /** The field sits over the EditText's content box, in the host's points. */
        fun follow() {
            if (closing) return
            val loc = IntArray(2)
            edit.getLocationInWindow(loc)
            val scale = UIScreen.mainScreen.scale
            val x = loc[0] + edit.compoundPaddingLeft
            val y = loc[1] + edit.compoundPaddingTop
            val w = max(0, edit.width - edit.compoundPaddingLeft - edit.compoundPaddingRight)
            val h = max(0, edit.height - edit.compoundPaddingTop - edit.compoundPaddingBottom)
            view.setFrame(CGRectMake(x / scale, y / scale, w / scale, h / scale))
            view.setHidden(!edit.isShown)
            view.alpha = edit.alpha.toDouble()
        }

        // ---- the native text, as UTF-16 offsets (UIKit's NSString offsets are the same)

        fun nativeText(): String = (field?.text ?: area?.text) ?: ""

        private fun setNativeText(s: String) {
            if (field != null) field.text = s else area!!.text = s
        }

        fun nativeSelection(): Pair<Int, Int> {
            val f = field
            if (f != null) {
                val r = f.selectedTextRange ?: return 0 to 0
                return f.offsetFromPosition(f.beginningOfDocument, r.start).toInt() to f.offsetFromPosition(f.beginningOfDocument, r.end).toInt()
            }
            val r = area!!.selectedRange
            return r.useContents { location.toInt() to (location + length).toInt() }
        }

        private fun setNativeSelection(a: Int, b: Int) {
            val f = field
            if (f != null) {
                val s = f.positionFromPosition(f.beginningOfDocument, a.toLong()) ?: return
                val e = f.positionFromPosition(f.beginningOfDocument, b.toLong()) ?: return
                f.selectedTextRange = f.textRangeFromPosition(s, e)
            } else {
                area!!.setSelectedRange(NSMakeRange(a.toULong(), (b - a).toULong()))
            }
        }

        /** The EditText's Editable (or selection) changed from the app side. */
        fun pushFromEdit() {
            if (applying || closing) return
            applying = true
            val s = edit.text.toString()
            if (nativeText() != s) setNativeText(s)
            setNativeSelection(edit.selectionStart, edit.selectionEnd)
            applying = false
        }

        /** UIKit changed the text: the Editable takes the difference. */
        fun nativeEdited() {
            if (applying || closing) return
            val (a, b) = nativeSelection()
            val mismatch = edit.applyNativeText(nativeText(), a, b)
            if (mismatch) pushFromEdit()
        }

        fun nativeSelectionChanged() {
            if (applying || closing) return
            val (a, b) = nativeSelection()
            edit.applyNativeSelection(a, b)
        }

        fun returnPressed() { edit.onEditorAction(actionId()) }

        fun endedEditing() { if (!closing) EditorOverlay.ended(this) }
    }

    // ------------------------------------------------------------------------------------------------ delegates

    private class FieldDelegate(private val s: Session) : NSObject(), UITextFieldDelegateProtocol {
        override fun textFieldShouldReturn(textField: UITextField): Boolean { s.returnPressed(); return false }
        override fun textFieldDidChangeSelection(textField: UITextField) { s.nativeSelectionChanged() }
        override fun textFieldDidEndEditing(textField: UITextField) { s.endedEditing() }
    }

    private class AreaDelegate(private val s: Session) : NSObject(), UITextViewDelegateProtocol {
        override fun textViewDidChange(textView: UITextView) { s.nativeEdited() }
        override fun textViewDidChangeSelection(textView: UITextView) { s.nativeSelectionChanged() }
        override fun textViewDidEndEditing(textView: UITextView) { s.endedEditing() }
    }

    private class ChangeTarget(private val block: () -> Unit) : NSObject() {
        @ObjCAction fun changed() { block() }
    }

    // ------------------------------------------------------------------------------------------------ fonts and colors

    private const val ACTION_MASK = 0xff
    private const val WGHT = 0x77676874

    private val fonts = HashMap<Pair<Int, Int>, UIFont>()

    private fun uiColor(argb: Int): UIColor = UIColor(
        red = ((argb shr 16) and 0xFF) / 255.0, green = ((argb shr 8) and 0xFF) / 255.0,
        blue = (argb and 0xFF) / 255.0, alpha = ((argb shr 24) and 0xFF) / 255.0,
    )

    /**
     * A UIFont for the droid typeface at `points`: the typeface's own font bytes through CoreText (the bundled Literata and
     * the like, weight axis included), or the system font at the typeface's weight when the bytes are not usable.
     */
    internal fun nativeFont(tf: Typeface?, points: Double): UIFont {
        val key = (tf?.hashCode() ?: 0) to points.toFloat().toBits()
        fonts[key]?.let { return it }
        val made = (if (tf != null) fromBytes(tf, points) else null) ?: UIFont.systemFontOfSize(points, weightOf(tf?.weight ?: 400))
        fonts[key] = made
        return made
    }

    private fun fromBytes(tf: Typeface, points: Double): UIFont? {
        val data = tf.source ?: return null
        val bytes = data.bytes
        if (bytes.isEmpty()) return null
        val cf = bytes.usePinned { CFDataCreate(null, it.addressOf(0).reinterpret<UByteVar>(), bytes.size.convert()) } ?: return null
        val desc0 = CTFontManagerCreateFontDescriptorFromData(cf)
        CFRelease(cf)
        if (desc0 == null) return null
        var desc = desc0
        val axes = try { tf.sk.variationAxes } catch (e: Throwable) { null }
        if (axes != null && axes.any { it.tag == "wght" }) {
            val tag = memScoped {
                val v = alloc<IntVar>().also { it.value = WGHT }
                CFNumberCreate(null, kCFNumberIntType, v.ptr)
            }
            val varied = CTFontDescriptorCreateCopyWithVariation(desc0, tag, tf.weight.toDouble())
            if (tag != null) CFRelease(tag)
            if (varied != null) { CFRelease(desc0); desc = varied }
        }
        val ct = CTFontCreateWithFontDescriptor(desc, points, null)
        CFRelease(desc)
        return ct?.let { CFBridgingRelease(it) as? UIFont }
    }

    private fun weightOf(weight: Int): Double = when {
        weight <= 100 -> UIFontWeightUltraLight
        weight <= 200 -> UIFontWeightThin
        weight <= 300 -> UIFontWeightLight
        weight <= 400 -> UIFontWeightRegular
        weight <= 500 -> UIFontWeightMedium
        weight <= 600 -> UIFontWeightSemibold
        weight <= 700 -> UIFontWeightBold
        weight <= 800 -> UIFontWeightHeavy
        else -> UIFontWeightBlack
    }
}
