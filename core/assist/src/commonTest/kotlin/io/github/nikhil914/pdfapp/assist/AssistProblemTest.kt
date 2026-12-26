package io.github.nikhil914.pdfapp.assist

import kotlin.test.Test
import kotlin.test.assertEquals

class AssistProblemTest {
    @Test
    fun saysEachProblemInEnglish() {
        val place = "Claude (api.anthropic.com)"
        val address = "http://localhost:11434/v1"
        val texts = mapOf(
            AssistProblem.Unexplained("No safe place.") to "No safe place.",
            AssistProblem.Quoting(AssistProblem.StoppedWithFault(place), "Overloaded") to
                "Claude (api.anthropic.com) stopped with a fault. It says: Overloaded",
            AssistProblem.AddressInvalid to "Enter an address that starts with https://",
            AssistProblem.AddressWithUserName to "Enter the address without a user name.",
            AssistProblem.AddressNotSecure to "Only a server on this computer can be used without https.",
            AssistProblem.NoModelChosen to "Choose a model.",
            AssistProblem.NoKey("Claude") to "Enter your key for Claude.",
            AssistProblem.KeyInvalid to "The key contains a character that keys never have. Copy it again.",
            AssistProblem.KeyNotStored("No safe place.") to "No safe place. The key is kept only until you close the app.",
            AssistProblem.SettingsNotSaved("disk full") to "The AI settings could not be saved: disk full",
            AssistProblem.PageWithoutText(2) to "Page 3 has no text to read. A scan has to go through text recognition first.",
            AssistProblem.PagesWithoutText to "These pages have no text to read. A scan has to go through text recognition first.",
            AssistProblem.DocumentTooLong to "The document is too long for this model. Choose fewer pages or another model.",
            AssistProblem.NoServer(address) to
                "No server answers at http://localhost:11434/v1. Start Ollama, LM Studio or another one first.",
            AssistProblem.Unreachable(place) to "Claude (api.anthropic.com) cannot be reached. Check the internet connection.",
            AssistProblem.KeyRefused(place) to "Claude (api.anthropic.com) did not accept the key.",
            AssistProblem.PaymentNeeded(place) to "Claude (api.anthropic.com) reports a problem with payment.",
            AssistProblem.NotAllowed(place) to "Claude (api.anthropic.com) does not allow this with your key.",
            AssistProblem.NothingFound(address) to "Nothing was found at http://localhost:11434/v1.",
            AssistProblem.ModelNotOffered(place, "small") to "Claude (api.anthropic.com) does not offer the model small.",
            AssistProblem.NoModels(place) to "Claude (api.anthropic.com) offers no models. Enter the name of one yourself.",
            AssistProblem.TooMuchText to
                "This is more text than the model can take in at once. Choose fewer pages or another model.",
            AssistProblem.LimitReached(place) to
                "Claude (api.anthropic.com) has reached a limit of your account. Wait a moment, or check your credit there.",
            AssistProblem.Overloaded(place) to "Claude (api.anthropic.com) is overloaded or has a fault. Try again later.",
            AssistProblem.Refused(place, 418) to "Claude (api.anthropic.com) refused the request (418).",
            AssistProblem.StoppedWithFault(place) to "Claude (api.anthropic.com) stopped with a fault.",
            AssistProblem.Declined("Claude") to "Claude declined to answer this.",
            AssistProblem.CutOff to "The answer reached the longest length this model may write, so its end is missing.",
            AssistProblem.BrokenOff to "The connection ended before the answer was complete.",
            AssistProblem.EmptyAnswer to "The model gave an empty answer.",
            AssistProblem.Stopped to "Stopped.",
            AssistProblem.PagesChanged to "The pages changed while this was being answered. Ask again.",
        )
        for ((problem, text) in texts) assertEquals(text, AssistException(problem).message)
    }

    @Test
    fun keepsWordsWithoutAKnownProblem() {
        val failure = AssistException("The phone's keystore could not store or read the key.")
        assertEquals("The phone's keystore could not store or read the key.", failure.message)
        assertEquals(AssistProblem.Unexplained("The phone's keystore could not store or read the key."), failure.problem)
    }
}
