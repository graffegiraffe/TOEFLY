import SwiftUI
import UIKit

/// The essay field of the Writing players (docs/07-ux-ui.md §3.12, EP-09): spell checking, autocorrection,
/// prediction and smart punctuation are off like on the exam, sentences still start with a capital letter, and only
/// text cut or copied in this editor can be pasted back.
struct EssayEditor: UIViewRepresentable {
    @Binding var text: String
    let controller: EssayEditorController
    var onBlur: () -> Void = {}

    func makeUIView(context: Context) -> EssayTextView {
        let view = EssayTextView()
        view.delegate = context.coordinator
        view.font = UIFont.preferredFont(forTextStyle: .body)
        view.adjustsFontForContentSizeCategory = true
        view.textColor = UIColor(Color.toefly.ink)
        view.backgroundColor = .clear
        view.autocorrectionType = .no
        view.spellCheckingType = .no
        view.inlinePredictionType = .no
        view.smartQuotesType = .no
        view.smartDashesType = .no
        view.smartInsertDeleteType = .no
        view.autocapitalizationType = .sentences
        view.textContentType = nil
        view.isScrollEnabled = false
        view.textContainerInset = UIEdgeInsets(top: 12, left: 8, bottom: 12, right: 8)
        view.accessibilityIdentifier = "writing-editor"
        view.accessibilityLabel = "Your response"
        view.text = text
        view.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        controller.textView = view
        return view
    }

    func updateUIView(_ view: EssayTextView, context _: Context) {
        if view.text != text {
            view.text = text
        }
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: EssayTextView, context _: Context) -> CGSize? {
        let width = proposal.width ?? 320
        let fitted = uiView.sizeThatFits(CGSize(width: width, height: .greatestFiniteMagnitude))
        return CGSize(width: width, height: max(280, fitted.height))
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(self)
    }

    @MainActor
    final class Coordinator: NSObject, UITextViewDelegate {
        var parent: EssayEditor

        init(_ parent: EssayEditor) {
            self.parent = parent
        }

        func textViewDidChange(_ textView: UITextView) {
            parent.text = textView.text ?? ""
        }

        func textViewDidEndEditing(_: UITextView) {
            parent.onBlur()
        }
    }
}

/// Cut, Paste, Undo and Redo of the toolbar act on the current text view.
@MainActor
final class EssayEditorController {
    weak var textView: EssayTextView?

    func cut() {
        textView?.cut(nil)
    }

    func paste() {
        textView?.paste(nil)
    }

    func undo() {
        textView?.undoManager?.undo()
    }

    func redo() {
        textView?.undoManager?.redo()
    }
}

/// A text view that pastes only what was cut or copied inside it (docs/07-ux-ui.md §3.12).
///
/// It remembers the pasteboard's `changeCount` after its own Cut or Copy and never reads the pasteboard's text
/// before the count matches: reading text that another app put there asks the student "Allow Paste?" and holds the
/// main thread until they answer. Cut and Paste edit the text themselves, so the toolbar works the same as the menu.
final class EssayTextView: UITextView {
    private var ownChange: Int?

    private var holdsOwnText: Bool {
        ownChange == UIPasteboard.general.changeCount
    }

    override func copy(_: Any?) {
        guard let range = selectedTextRange, !range.isEmpty, let piece = text(in: range) else { return }
        UIPasteboard.general.string = piece
        ownChange = UIPasteboard.general.changeCount
    }

    override func cut(_ sender: Any?) {
        guard let range = selectedTextRange, !range.isEmpty, isEditable else { return }
        copy(sender)
        replace(range, withText: "")
        delegate?.textViewDidChange?(self)
    }

    override func paste(_: Any?) {
        guard holdsOwnText, isEditable, let range = selectedTextRange, let clip = UIPasteboard.general.string else {
            return
        }
        replace(range, withText: clip)
        delegate?.textViewDidChange?(self)
    }

    override func canPerformAction(_ action: Selector, withSender sender: Any?) -> Bool {
        if action == #selector(paste(_:)) {
            return holdsOwnText && super.canPerformAction(action, withSender: sender)
        }
        return super.canPerformAction(action, withSender: sender)
    }
}
