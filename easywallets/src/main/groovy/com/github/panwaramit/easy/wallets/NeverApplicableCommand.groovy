package com.github.panwaramit.easy.wallets

import de.hybris.platform.payment.commands.IsApplicableCommand
import de.hybris.platform.payment.commands.request.IsApplicableCommandReqest
import de.hybris.platform.payment.commands.result.IsApplicableCommandResult
import groovy.transform.CompileStatic

/** Stops the normal card payment from ever choosing this provider, which only takes money of wallets. */
@CompileStatic
class NeverApplicableCommand implements IsApplicableCommand {

    @Override
    IsApplicableCommandResult perform(IsApplicableCommandReqest request) {
        return new IsApplicableCommandResult(false)
    }
}
