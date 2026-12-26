package io.github.nikhil914.pdfapp.assistant

import androidx.compose.runtime.Composable
import io.github.nikhil914.pdfapp.assist.AssistProblem
import io.github.nikhil914.pdfapp.assistant.resources.Res
import io.github.nikhil914.pdfapp.assistant.resources.problem_address_invalid
import io.github.nikhil914.pdfapp.assistant.resources.problem_address_not_secure
import io.github.nikhil914.pdfapp.assistant.resources.problem_address_with_user_name
import io.github.nikhil914.pdfapp.assistant.resources.problem_broken_off
import io.github.nikhil914.pdfapp.assistant.resources.problem_cut_off
import io.github.nikhil914.pdfapp.assistant.resources.problem_declined
import io.github.nikhil914.pdfapp.assistant.resources.problem_document_too_long
import io.github.nikhil914.pdfapp.assistant.resources.problem_empty_answer
import io.github.nikhil914.pdfapp.assistant.resources.problem_key_invalid
import io.github.nikhil914.pdfapp.assistant.resources.problem_key_not_stored
import io.github.nikhil914.pdfapp.assistant.resources.problem_key_refused
import io.github.nikhil914.pdfapp.assistant.resources.problem_limit_reached
import io.github.nikhil914.pdfapp.assistant.resources.problem_model_not_offered
import io.github.nikhil914.pdfapp.assistant.resources.problem_no_key
import io.github.nikhil914.pdfapp.assistant.resources.problem_no_model_chosen
import io.github.nikhil914.pdfapp.assistant.resources.problem_no_models
import io.github.nikhil914.pdfapp.assistant.resources.problem_no_server
import io.github.nikhil914.pdfapp.assistant.resources.problem_not_allowed
import io.github.nikhil914.pdfapp.assistant.resources.problem_nothing_found
import io.github.nikhil914.pdfapp.assistant.resources.problem_overloaded
import io.github.nikhil914.pdfapp.assistant.resources.problem_page_without_text
import io.github.nikhil914.pdfapp.assistant.resources.problem_pages_changed
import io.github.nikhil914.pdfapp.assistant.resources.problem_pages_without_text
import io.github.nikhil914.pdfapp.assistant.resources.problem_payment_needed
import io.github.nikhil914.pdfapp.assistant.resources.problem_quoting
import io.github.nikhil914.pdfapp.assistant.resources.problem_refused
import io.github.nikhil914.pdfapp.assistant.resources.problem_settings_not_saved
import io.github.nikhil914.pdfapp.assistant.resources.problem_stopped
import io.github.nikhil914.pdfapp.assistant.resources.problem_stopped_with_fault
import io.github.nikhil914.pdfapp.assistant.resources.problem_too_much_text
import io.github.nikhil914.pdfapp.assistant.resources.problem_unreachable
import org.jetbrains.compose.resources.stringResource

internal val AssistProblem.explanation: String
    @Composable get() = when (this) {
        is AssistProblem.Unexplained -> words
        is AssistProblem.Quoting -> stringResource(Res.string.problem_quoting, problem.explanation, words)
        AssistProblem.AddressInvalid -> stringResource(Res.string.problem_address_invalid)
        AssistProblem.AddressWithUserName -> stringResource(Res.string.problem_address_with_user_name)
        AssistProblem.AddressNotSecure -> stringResource(Res.string.problem_address_not_secure)
        AssistProblem.NoModelChosen -> stringResource(Res.string.problem_no_model_chosen)
        is AssistProblem.NoKey -> stringResource(Res.string.problem_no_key, service)
        AssistProblem.KeyInvalid -> stringResource(Res.string.problem_key_invalid)
        is AssistProblem.KeyNotStored -> stringResource(Res.string.problem_key_not_stored, reason)
        is AssistProblem.SettingsNotSaved -> stringResource(Res.string.problem_settings_not_saved, reason)
        is AssistProblem.PageWithoutText -> stringResource(Res.string.problem_page_without_text, page + 1)
        AssistProblem.PagesWithoutText -> stringResource(Res.string.problem_pages_without_text)
        AssistProblem.DocumentTooLong -> stringResource(Res.string.problem_document_too_long)
        is AssistProblem.NoServer -> stringResource(Res.string.problem_no_server, address)
        is AssistProblem.Unreachable -> stringResource(Res.string.problem_unreachable, place)
        is AssistProblem.KeyRefused -> stringResource(Res.string.problem_key_refused, place)
        is AssistProblem.PaymentNeeded -> stringResource(Res.string.problem_payment_needed, place)
        is AssistProblem.NotAllowed -> stringResource(Res.string.problem_not_allowed, place)
        is AssistProblem.NothingFound -> stringResource(Res.string.problem_nothing_found, address)
        is AssistProblem.ModelNotOffered -> stringResource(Res.string.problem_model_not_offered, place, model)
        is AssistProblem.NoModels -> stringResource(Res.string.problem_no_models, place)
        AssistProblem.TooMuchText -> stringResource(Res.string.problem_too_much_text)
        is AssistProblem.LimitReached -> stringResource(Res.string.problem_limit_reached, place)
        is AssistProblem.Overloaded -> stringResource(Res.string.problem_overloaded, place)
        is AssistProblem.Refused -> stringResource(Res.string.problem_refused, place, status)
        is AssistProblem.StoppedWithFault -> stringResource(Res.string.problem_stopped_with_fault, place)
        is AssistProblem.Declined -> stringResource(Res.string.problem_declined, place)
        AssistProblem.CutOff -> stringResource(Res.string.problem_cut_off)
        AssistProblem.BrokenOff -> stringResource(Res.string.problem_broken_off)
        AssistProblem.EmptyAnswer -> stringResource(Res.string.problem_empty_answer)
        AssistProblem.Stopped -> stringResource(Res.string.problem_stopped)
        AssistProblem.PagesChanged -> stringResource(Res.string.problem_pages_changed)
    }
