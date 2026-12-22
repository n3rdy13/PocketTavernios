@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.pockettavern.app

import com.pockettavern.app.util.DebugLogger
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.CompletableDeferred
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.openZip
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation
import platform.AVFAudio.AVSpeechBoundary
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.setActive
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.CoreGraphics.CGRectMake
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSError
import platform.Foundation.NSItemProvider
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import platform.UIKit.UIBarButtonItem
import platform.UIKit.UIBarButtonSystemItem
import platform.UIKit.UIColor
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIFont
import platform.UIKit.UIFontTextStyleBody
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UINavigationController
import platform.UIKit.UIPasteboard
import platform.UIKit.UIPresentationController
import platform.UIKit.UIAdaptivePresentationControllerDelegateProtocol
import platform.UIKit.UISheetPresentationControllerDetent
import platform.UIKit.UITextView
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.labelColor
import platform.UIKit.navigationItem
import platform.UIKit.popoverPresentationController
import platform.UIKit.presentationController
import platform.UIKit.sheetPresentationController
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy

class IosPlatform : Platform {
    override val files: FileSystem = FileSystem.SYSTEM
    override val dataDir: Path =
        (NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).first() as String).toPath()
    override val tempDir: Path = NSTemporaryDirectory().toPath() / "PocketTavern"
    override val http = HttpClient(Darwin) {
        engine {
            configureSession {
                // Slow home servers can take minutes before the first word.
                timeoutIntervalForRequest = 600.0
                timeoutIntervalForResource = 3600.0
            }
        }
    }

    // UIKit holds delegates weakly, so they are kept here while in use.
    private var pickerDelegate: NSObject? = null

    override fun openZip(path: Path): FileSystem = files.openZip(path)

    // ── Keychain ─────────────────────────────────────────────────────────────

    override fun loadSecret(name: String): String? = memScoped {
        val query = keychainQuery(name)
        CFDictionaryAddValue(query, kSecReturnData, kCFBooleanTrue)
        val result = alloc<CFTypeRefVar>()
        val status = SecItemCopyMatching(query, result.ptr)
        CFRelease(query)
        if (status != errSecSuccess) {
            if (status != errSecItemNotFound) DebugLogger.log("Keychain read failed: $status")
            return null
        }
        (CFBridgingRelease(result.value) as? NSData)?.toByteArray()?.decodeToString()
    }

    override fun saveSecret(name: String, value: String): Boolean {
        val lookup = keychainQuery(name)
        val removed = SecItemDelete(lookup)
        CFRelease(lookup)
        if (value.isEmpty()) return removed == errSecSuccess || removed == errSecItemNotFound
        val query = keychainQuery(name)
        val data = CFBridgingRetain(value.encodeToByteArray().toNSData())
        CFDictionaryAddValue(query, kSecValueData, data)
        CFDictionaryAddValue(query, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
        val status = SecItemAdd(query, null)
        CFRelease(data)
        CFRelease(query)
        if (status != errSecSuccess) DebugLogger.log("Keychain write failed: $status")
        return status == errSecSuccess
    }

    private fun keychainQuery(name: String) =
        CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)!!.also { dict ->
            CFDictionaryAddValue(dict, kSecClass, kSecClassGenericPassword)
            for ((key, text) in listOf(kSecAttrService to "PocketTavern", kSecAttrAccount to name)) {
                val value = CFBridgingRetain(text)
                CFDictionaryAddValue(dict, key, value)  // the dictionary keeps its own reference
                CFRelease(value)
            }
        }

    // ── Read aloud ───────────────────────────────────────────────────────────

    private val synthesizer = AVSpeechSynthesizer()
    private val speech = SpeechDelegate()

    override fun speak(text: String, rate: Float, onDone: () -> Unit) {
        val session = AVAudioSession.sharedInstance()
        // "Playback" keeps reading with the ring switch on silent and the screen locked.
        session.setCategory(AVAudioSessionCategoryPlayback, null)
        session.setActive(true, null)
        val utterance = AVSpeechUtterance.speechUtteranceWithString(text)
        utterance.rate = rate
        speech.current = utterance
        speech.onDone = onDone
        synthesizer.delegate = speech
        synthesizer.speakUtterance(utterance)
    }

    override fun stopSpeaking() {
        speech.current = null
        synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
        releaseAudio()
    }

    private class SpeechDelegate : NSObject(), AVSpeechSynthesizerDelegateProtocol {
        var current: AVSpeechUtterance? = null
        var onDone: () -> Unit = {}

        override fun speechSynthesizer(synthesizer: AVSpeechSynthesizer, didFinishSpeechUtterance: AVSpeechUtterance) = onMain {
            if (didFinishSpeechUtterance == current) {
                current = null
                releaseAudio()
                onDone()
            }
        }
    }

    // ── Running in the background ────────────────────────────────────────────

    override fun beginBackgroundWork(onExpired: () -> Unit): () -> Unit {
        val app = UIApplication.sharedApplication
        var task = UIBackgroundTaskInvalid
        val end = {
            if (task != UIBackgroundTaskInvalid) {
                app.endBackgroundTask(task)
                task = UIBackgroundTaskInvalid
            }
        }
        task = app.beginBackgroundTaskWithName("Reply") {
            DebugLogger.log("iOS ended background time; keeping the partial reply")
            onExpired()
            end()
        }
        return { onMain(end) }
    }

    // ── Pickers and sharing ──────────────────────────────────────────────────

    override suspend fun pickFiles(multiple: Boolean): List<PickedFile> {
        val top = topController() ?: return emptyList()
        val result = CompletableDeferred<List<NSURL>>()
        val picker = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeItem), asCopy = true)
        picker.allowsMultipleSelection = multiple
        val delegate = object : NSObject(), UIDocumentPickerDelegateProtocol {
            override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
                result.complete(didPickDocumentsAtURLs.filterIsInstance<NSURL>())
            }
            override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) { result.complete(emptyList()) }
        }
        pickerDelegate = delegate
        picker.delegate = delegate
        top.presentViewController(picker, true, null)
        return result.await().mapNotNull { url -> url.path?.let { PickedFile(url.lastPathComponent ?: "file", it.toPath()) } }
            .also { pickerDelegate = null }
    }

    override suspend fun pickPhoto(): ByteArray? {
        val top = topController() ?: return null
        val chosen = CompletableDeferred<NSItemProvider?>()
        val picker = PHPickerViewController(PHPickerConfiguration().apply {
            selectionLimit = 1
            filter = PHPickerFilter.imagesFilter
        })
        val delegate = object : NSObject(), PHPickerViewControllerDelegateProtocol, UIAdaptivePresentationControllerDelegateProtocol {
            override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
                picker.dismissViewControllerAnimated(true, null)
                chosen.complete((didFinishPicking.firstOrNull() as? PHPickerResult)?.itemProvider)
            }
            override fun presentationControllerDidDismiss(presentationController: UIPresentationController) { chosen.complete(null) }
        }
        pickerDelegate = delegate
        picker.delegate = delegate
        top.presentViewController(picker, true, null)
        picker.presentationController?.delegate = delegate
        val provider = chosen.await()
        pickerDelegate = null
        if (provider == null) return null
        val loaded = CompletableDeferred<ByteArray?>()
        provider.loadDataRepresentationForTypeIdentifier("public.image") { data, error ->
            if (data == null) DebugLogger.log("Photo could not be loaded: ${error?.localizedDescription}")
            // Going through UIImage turns HEIC and rotated photos into something every platform can read.
            loaded.complete(data?.let { UIImage.imageWithData(it) }?.let { UIImageJPEGRepresentation(it, 0.92) }?.toByteArray())
        }
        return loaded.await()
    }

    override fun shareFile(path: Path) {
        val top = topController() ?: return
        val sheet = UIActivityViewController(listOf(NSURL.fileURLWithPath(path.toString())), null)
        sheet.popoverPresentationController?.let { popover ->  // required on iPad
            popover.sourceView = top.view
            popover.sourceRect = top.view.bounds.useContents { CGRectMake(size.width / 2, size.height / 2, 1.0, 1.0) }
        }
        top.presentViewController(sheet, true, null)
    }

    override fun copyText(text: String) { UIPasteboard.generalPasteboard.string = text }

    // ── Native text view, so the system's Speak / Copy / Look Up menu works ──

    override fun showSelectableText(title: String, text: String) {
        val top = topController() ?: return
        val page = SelectTextController(text)
        page.navigationItem.title = title
        val nav = UINavigationController(rootViewController = page)
        nav.overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark
        nav.view.backgroundColor = sheetColor
        nav.sheetPresentationController?.apply {
            detents = listOf(UISheetPresentationControllerDetent.mediumDetent(), UISheetPresentationControllerDetent.largeDetent())
            prefersGrabberVisible = true
        }
        top.presentViewController(nav, true, null)
    }

    private fun topController(): UIViewController? {
        val windows = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
            .flatMap { it.windows.filterIsInstance<UIWindow>() }
        var top = (windows.firstOrNull { it.isKeyWindow() } ?: windows.firstOrNull())?.rootViewController
        while (true) top = top?.presentedViewController?.takeIf { !it.isBeingDismissed() } ?: return top
    }
}

// Solid, because newer iOS versions make half-height sheets see-through.
private val sheetColor = UIColor(red = 0.07, green = 0.07, blue = 0.10, alpha = 1.0)

private class SelectTextController(private val text: String) : UIViewController(nibName = null, bundle = null) {
    private val textView = UITextView()

    override fun loadView() {
        textView.text = text
        textView.setEditable(false)
        textView.setSelectable(true)
        textView.font = UIFont.preferredFontForTextStyle(UIFontTextStyleBody)
        textView.adjustsFontForContentSizeCategory = true
        textView.backgroundColor = sheetColor
        textView.textColor = UIColor.labelColor
        textView.textContainerInset = platform.UIKit.UIEdgeInsetsMake(16.0, 12.0, 32.0, 12.0)
        view = textView
    }

    override fun viewDidLoad() {
        super.viewDidLoad()
        navigationItem.rightBarButtonItem = UIBarButtonItem(
            barButtonSystemItem = UIBarButtonSystemItem.UIBarButtonSystemItemDone,
            target = this, action = platform.objc.sel_registerName("close"),
        )
    }

    override fun viewDidAppear(animated: Boolean) {
        super.viewDidAppear(animated)
        // Start with everything selected; the handles can be dragged from there.
        textView.becomeFirstResponder()
        textView.selectAll(null)
    }

    @kotlinx.cinterop.ObjCAction
    fun close() = dismissViewControllerAnimated(true, null)
}

private fun releaseAudio() {
    AVAudioSession.sharedInstance().setActive(false, AVAudioSessionSetActiveOptionNotifyOthersOnDeactivation, null)
}

private fun onMain(block: () -> Unit) = dispatch_async(dispatch_get_main_queue()) { block() }

private fun NSData.toByteArray(): ByteArray {
    val out = ByteArray(length.toInt())
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

private fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }
