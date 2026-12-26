package io.github.nikhil914.pdfapp.assist

/**
 * Why there is no answer, no model or no connection. [message] says it in English, for logs and where
 * no translation is at hand. No problem ever holds a key.
 *
 * A `place` is where text goes: the service with its host, or the host alone.
 */
sealed class AssistProblem(val message: String) {
    /** Told in words that came from elsewhere, such as the system's password store. */
    data class Unexplained(val words: String) : AssistProblem(words)

    /** [problem] with what the service itself said about it. */
    data class Quoting(val problem: AssistProblem, val words: String) : AssistProblem("${problem.message} It says: $words")

    // Before anything is sent.
    data object AddressInvalid : AssistProblem("Enter an address that starts with https://")
    data object AddressWithUserName : AssistProblem("Enter the address without a user name.")
    data object AddressNotSecure : AssistProblem("Only a server on this computer can be used without https.")
    data object NoModelChosen : AssistProblem("Choose a model.")
    data class NoKey(val service: String) : AssistProblem("Enter your key for $service.")
    data object KeyInvalid : AssistProblem("The key contains a character that keys never have. Copy it again.")
    data class KeyNotStored(val reason: String) : AssistProblem("$reason The key is kept only until you close the app.")
    data class SettingsNotSaved(val reason: String) : AssistProblem("The AI settings could not be saved: $reason")

    /** @property page counted from zero */
    data class PageWithoutText(val page: Int) :
        AssistProblem("Page ${page + 1} has no text to read. A scan has to go through text recognition first.")
    data object PagesWithoutText :
        AssistProblem("These pages have no text to read. A scan has to go through text recognition first.")
    data object DocumentTooLong :
        AssistProblem("The document is too long for this model. Choose fewer pages or another model.")

    // Refused by the service, or not reached.
    data class NoServer(val address: String) :
        AssistProblem("No server answers at $address. Start Ollama, LM Studio or another one first.")
    data class Unreachable(val place: String) : AssistProblem("$place cannot be reached. Check the internet connection.")
    data class KeyRefused(val place: String) : AssistProblem("$place did not accept the key.")
    data class PaymentNeeded(val place: String) : AssistProblem("$place reports a problem with payment.")
    data class NotAllowed(val place: String) : AssistProblem("$place does not allow this with your key.")
    data class NothingFound(val address: String) : AssistProblem("Nothing was found at $address.")
    data class ModelNotOffered(val place: String, val model: String) : AssistProblem("$place does not offer the model $model.")
    data class NoModels(val place: String) : AssistProblem("$place offers no models. Enter the name of one yourself.")
    data object TooMuchText :
        AssistProblem("This is more text than the model can take in at once. Choose fewer pages or another model.")
    data class LimitReached(val place: String) :
        AssistProblem("$place has reached a limit of your account. Wait a moment, or check your credit there.")
    data class Overloaded(val place: String) : AssistProblem("$place is overloaded or has a fault. Try again later.")
    data class Refused(val place: String, val status: Int) : AssistProblem("$place refused the request ($status).")

    // While the answer arrives.
    data class StoppedWithFault(val place: String) : AssistProblem("$place stopped with a fault.")
    data class Declined(val place: String) : AssistProblem("$place declined to answer this.")
    data object CutOff : AssistProblem("The answer reached the longest length this model may write, so its end is missing.")
    data object BrokenOff : AssistProblem("The connection ended before the answer was complete.")
    data object EmptyAnswer : AssistProblem("The model gave an empty answer.")
    data object Stopped : AssistProblem("Stopped.")
    data object PagesChanged : AssistProblem("The pages changed while this was being answered. Ask again.")
}
