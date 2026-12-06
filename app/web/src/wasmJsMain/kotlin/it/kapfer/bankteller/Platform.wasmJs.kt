@file:OptIn(ExperimentalWasmJsInterop::class)

package it.kapfer.bankteller

import web.window.window
import js.reflect.unsafeCast
import js.promise.await
import kotlin.js.JsAny
import kotlin.js.ExperimentalWasmJsInterop
import js.promise.Promise

class WasmPlatform : Platform {
    override val name: String = "Web with Kotlin/Wasm"
}

actual fun getPlatform(): Platform = WasmPlatform()

actual fun getCurrentPathname(): String = window.location.pathname
actual fun getCurrentSearch(): String = window.location.search
actual fun openUrlInNewTab(url: String) { window.open(url = url, target = unsafeCast("_blank")) }
actual fun redirectTo(url: String) { window.location.href = url }

/**
 * Creates a JS Uint8Array of the given size.
 */
@JsFun("(size) => new Uint8Array(size)")
private external fun createUint8Array(size: Int): JsAny

/**
 * Sets a single byte in a JS Uint8Array at the given index.
 */
@JsFun("(array, index, value) => { array[index] = value; }")
private external fun setUint8(array: JsAny, index: Int, value: Byte)

/**
 * Converts a Kotlin ByteArray to a JS Uint8Array by creating the typed array
 * in JS and filling it element-by-element. This is the canonical Kotlin/Wasm
 * pattern — there is no direct ByteArray→Uint8Array interop.
 */
private fun byteArrayToUint8Array(bytes: ByteArray): JsAny {
    val uint8Array = createUint8Array(bytes.size)
    for (i in bytes.indices) {
        setUint8(uint8Array, i, bytes[i])
    }
    return uint8Array
}

/**
 * Converts a JS Uint8Array back to a Kotlin ByteArray.
 * Uses @JsFun to build a regular array, then maps in Kotlin.
 */
@JsFun("(arr) => Array.from(arr)")
private external fun uint8ArrayToJsArray(arr: JsAny): JsAny

@JsFun("(arr, i) => arr[i]")
private external fun jsArrayGet(arr: JsAny, i: Int): Int

@JsFun("(arr) => arr.length")
private external fun jsArrayLength(arr: JsAny): Int

private fun uint8ArrayToByteArray(arr: JsAny): ByteArray {
    val jsArr = uint8ArrayToJsArray(arr)
    val len = jsArrayLength(jsArr)
    return ByteArray(len) { jsArrayGet(jsArr, it).toByte() }
}

/**
 * Pre-scales image bytes using the browser's native canvas API with
 * imageSmoothingEnabled=true for proper anti-aliased downscaling.
 */
actual suspend fun preScaleImageBytes(srcBytes: ByteArray, dstWidth: Int, dstHeight: Int): ByteArray? {
    return try {
        consoleLog("preScaleImageBytes: start, ${srcBytes.size} bytes, target ${dstWidth}x${dstHeight}")
        val jsBytes = byteArrayToUint8Array(srcBytes)
        consoleLog("preScaleImageBytes: jsBytes created")
        val result = preScaleImageBytesJs(jsBytes, dstWidth, dstHeight).await()
        consoleLog("preScaleImageBytes: JS returned result")
        val byteArray = uint8ArrayToByteArray(result)
        consoleLog("preScaleImageBytes: converted to ByteArray, ${byteArray.size} bytes")
        byteArray
    } catch (e: Throwable) {
        consoleLog("preScaleImageBytes: FAILED: ${e.message}")
        null
    }
}

@JsFun("(msg) => console.log(msg)")
private external fun consoleLogJs(msg: String)

actual fun consoleLog(msg: String) {
    consoleLogJs(msg)
}

// F3: the FRACTIONAL device pixel ratio, unrounded — Compose for Web
// uses this exact value as the layout density, so every dp derivation
// must follow it (a Math.round here misclassifies Windows 125%/150%
// scaling: DPR 1.5 turns a 1200px window into 800dp, not 600dp).
@JsFun("() => { try { return (typeof window !== 'undefined' && window.devicePixelRatio) ? window.devicePixelRatio : 1.0; } catch (e) { return 1.0; } }")
private external fun devicePixelRatioJs(): Double

actual fun devicePixelRatio(): Double = devicePixelRatioJs()

@JsFun("(key) => window.localStorage.getItem(key)")
private external fun localStorageGetJs(key: String): String?

@JsFun("(key, value) => window.localStorage.setItem(key, value)")
private external fun localStorageSetJs(key: String, value: String)

@JsFun("(key) => window.localStorage.removeItem(key)")
private external fun localStorageRemoveJs(key: String)

actual fun localStorageGet(key: String): String? = localStorageGetJs(key)
actual fun localStorageSet(key: String, value: String) { localStorageSetJs(key, value) }
actual fun localStorageRemove(key: String) { localStorageRemoveJs(key) }

@JsFun("() => Date.now()")
private external fun dateNowJs(): Double

actual fun getCurrentEpochMillis(): Long = dateNowJs().toLong()

@JsFun("(value) => { const t = Date.parse(value); return isNaN(t) ? null : t; }")
private external fun parseRfc3339Js(value: String): Double?

actual fun parseRfc3339ToEpochMillis(value: String?): Long? {
    if (value == null) return null
    return parseRfc3339Js(value)?.toLong()
}

@JsFun("(text) => navigator.clipboard.writeText(text)")
private external fun copyToClipboardJs(text: String)

actual fun copyToClipboard(text: String) {
    copyToClipboardJs(text)
}

@JsFun("(url) => window.open(url, 'bankteller_sandbox_credentials', 'width=460,height=580,resizable=yes')")
private external fun openSandboxCredentialsPopupJs(url: String)

actual fun openSandboxCredentialsPopup(url: String) {
    openSandboxCredentialsPopupJs(url)
}

@JsFun(
    "() => { try { window.localStorage.setItem('bankteller_sandbox_popup_open', '1'); " +
            "window.addEventListener('unload', () => window.localStorage.removeItem('bankteller_sandbox_popup_open')); " +
            "window.addEventListener('storage', (e) => { " +
            "if (e.key === 'bankteller_sandbox_popup_open' && e.newValue === null) { window.close(); } }); " +
            "} catch (e) {} }"
)
private external fun setSandboxPopupOpenMarkerJs()

actual fun setSandboxPopupOpenMarker() {
    setSandboxPopupOpenMarkerJs()
}

@JsFun(
    "() => { try { const w = window.open('', 'bankteller_sandbox_credentials'); " +
            "if (w) { w.close(); return true; } return false; } catch (e) { return false; } }"
)
private external fun closeNamedSandboxCredentialsPopupJs(): Boolean

actual fun closeNamedSandboxCredentialsPopup(): Boolean = closeNamedSandboxCredentialsPopupJs()

@JsFun("(title) => { document.title = title; }")
private external fun setDocumentTitleJs(title: String)

actual fun setDocumentTitle(title: String) {
    setDocumentTitleJs(title)
}

@JsFun("(callback) => { try { window.addEventListener('focus', () => callback()); } catch (e) {} }")
private external fun registerWindowFocusListenerJs(callback: () -> Unit)

actual fun registerWindowFocusListener(callback: () -> Unit) {
    registerWindowFocusListenerJs(callback)
}

@JsFun("(value) => { try { return decodeURIComponent(value); } catch (e) { return null; } }")
private external fun decodeUriComponentJs(value: String): String?

actual fun decodeUriComponent(value: String): String? {
    return decodeUriComponentJs(value)
}

@JsFun("() => navigator.language")
private external fun browserLocaleTagJs(): String

actual fun browserLocaleTag(): String = browserLocaleTagJs()

@JsFun("() => (typeof window !== 'undefined' && window.innerWidth) ? window.innerWidth : null")
private external fun viewportWidthPxJs(): Int?

actual fun viewportWidthPx(): Int? = viewportWidthPxJs()

@JsFun("(value, localeTag, fractionDigits) => new Intl.NumberFormat(localeTag, { minimumFractionDigits: fractionDigits, maximumFractionDigits: fractionDigits }).format(value)")
private external fun numberFormatJs(value: Double, localeTag: String, fractionDigits: Int): String

actual fun formatAmountForLocale(amount: String, currency: String, localeTag: String): String {
    // The code suffix composes onto the amount-only half (task 13.7) —
    // the two halves are also consumed separately by the mixed-currency
    // hero subtotals' aligned figure block.
    val number = formatAmountNumberForLocale(amount, currency, localeTag)
    return "$number $currency"
}

actual fun formatAmountNumberForLocale(amount: String, currency: String, localeTag: String): String {
    val value = amount.toDoubleOrNull()
        // Unparseable input (defensive — the API contract is decimal strings):
        // render verbatim rather than masking the data with a wrong number.
        ?: return amount
    return numberFormatJs(value, localeTag, currencyFractionDigits(currency))
}

@JsFun("(epochMillis, localeTag) => { try { return new Intl.DateTimeFormat(localeTag, { dateStyle: 'short' }).format(new Date(epochMillis)); } catch (e) { return null; } }")
private external fun dateFormatJs(epochMillis: Double, localeTag: String): String?

actual fun formatDateForLocale(epochMillis: Long, localeTag: String): String? =
    dateFormatJs(epochMillis.toDouble(), localeTag)

@JsFun("(epochMillis, localeTag) => { try { return new Intl.DateTimeFormat(localeTag, { year: 'numeric', month: 'long', day: 'numeric' }).format(new Date(epochMillis)); } catch (e) { return null; } }")
private external fun dateFormatLongJs(epochMillis: Double, localeTag: String): String?

actual fun formatDateLongForLocale(epochMillis: Long, localeTag: String): String? =
    dateFormatLongJs(epochMillis.toDouble(), localeTag)

/**
 * Patches Compose for Web's hidden backing input (`class="compose-backing-field"`
 * — see upstream `ImeOptions.createDomElement`, which hardcodes
 * `autocorrect="on"` / `autocomplete="off"`) with credential semantics.
 *
 * The backing input lives INSIDE the ComposeViewport's open shadow root — a
 * document-level `querySelectorAll` never pierce it (fourth-round browser
 * verification caught the patch silently matching zero elements), so the
 * collector walks every element's shadowRoot in addition to the document
 * tree.
 *
 * Applied immediately AND over the next few animation frames: the backing
 * element is created per editing session in the same event as the focus
 * change, so the immediate pass may run before it exists. The
 * capitalization/spellcheck attributes are field-agnostic, so they go on
 * every collected backing field; the `autocomplete` TOKEN is not — it
 * describes the field being edited, so it is scoped to the element that
 * actually holds focus (walked through open shadow roots). A still-live
 * sibling field therefore never carries the focused field's token; when a
 * field gains focus the patcher runs again for it. Once the DOM attributes are
 * set, the browser stops capitalizing, auto-spacing after ".", suggesting
 * corrections, and offers credential autofill instead.
 */
@JsFun(
    "(autocomplete) => { " +
        "const collect = () => { " +
        "  const out = Array.prototype.slice.call(document.querySelectorAll('.compose-backing-field')); " +
        "  const all = document.querySelectorAll('*'); " +
        "  for (let i = 0; i < all.length; i++) { " +
        "    if (all[i].shadowRoot) { " +
        "      out.push.apply(out, all[i].shadowRoot.querySelectorAll('.compose-backing-field')); " +
        "    } " +
        "  } " +
        "  return out; " +
        "}; " +
        "const deepActiveElement = () => { " +
        "  let el = document.activeElement; " +
        "  while (el && el.shadowRoot && el.shadowRoot.activeElement) { " +
        "    el = el.shadowRoot.activeElement; " +
        "  } " +
        "  return el; " +
        "}; " +
        "const patch = () => { " +
        "  try { " +
        "    const focused = deepActiveElement(); " +
        "    const fields = collect(); " +
        "    for (let i = 0; i < fields.length; i++) { " +
        "      const el = fields[i]; " +
        "      el.setAttribute('autocorrect', 'off'); " +
        "      el.setAttribute('autocapitalize', 'off'); " +
        "      el.setAttribute('spellcheck', 'false'); " +
        "      if (el === focused) { el.setAttribute('autocomplete', autocomplete); } " +
        "    } " +
        "  } catch (e) {} " +
        "}; " +
        "patch(); " +
        "let frames = 0; " +
        "const tick = () => { patch(); frames++; if (frames < 8) { requestAnimationFrame(tick); setTimeout(tick, 50); } }; " +
        "requestAnimationFrame(tick); setTimeout(tick, 50); }"
)
private external fun applyLoginCredentialFieldHintsJs(autocomplete: String)

actual fun applyLoginCredentialFieldHints(field: LoginCredentialField) {
    applyLoginCredentialFieldHintsJs(loginCredentialAutocompleteToken(field))
}

/**
 * JS interop: takes a Uint8Array of PNG bytes, pre-scales the image using
 * browser canvas with smoothing, and returns a Uint8Array of scaled PNG bytes.
 */
@JsFun("(srcBytes, dstWidth, dstHeight) => new Promise(function(resolve, reject) { const srcBuffer = srcBytes.buffer.slice(srcBytes.byteOffset, srcBytes.byteOffset + srcBytes.byteLength); const blob = new Blob([srcBuffer], { type: 'image/png' }); createImageBitmap(blob).then(function(imageBitmap) { const canvas = new OffscreenCanvas(dstWidth, dstHeight); const ctx = canvas.getContext('2d'); ctx.imageSmoothingEnabled = true; ctx.imageSmoothingQuality = 'high'; ctx.drawImage(imageBitmap, 0, 0, dstWidth, dstHeight); imageBitmap.close(); canvas.convertToBlob({ type: 'image/png' }).then(function(pngBlob) { pngBlob.arrayBuffer().then(function(arrayBuffer) { resolve(new Uint8Array(arrayBuffer)); }); }).catch(reject); }).catch(reject); })")
private external fun preScaleImageBytesJs(srcBytes: JsAny, dstWidth: Int, dstHeight: Int): Promise<JsAny>
