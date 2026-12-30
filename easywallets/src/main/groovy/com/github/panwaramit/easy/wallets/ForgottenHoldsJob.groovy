package com.github.panwaramit.easy.wallets

import de.hybris.platform.core.PK
import de.hybris.platform.cronjob.enums.CronJobResult
import de.hybris.platform.cronjob.enums.CronJobStatus
import de.hybris.platform.cronjob.model.CronJobModel
import de.hybris.platform.servicelayer.cronjob.AbstractJobPerformable
import de.hybris.platform.servicelayer.cronjob.PerformResult
import groovy.transform.CompileStatic
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/** Releases money that was put on hold by customers who then went away, or by a server that stopped. */
@CompileStatic
class ForgottenHoldsJob extends AbstractJobPerformable<CronJobModel> {

    private static final Logger LOG = LoggerFactory.getLogger(ForgottenHoldsJob)
    private static final long FORGOTTEN_AFTER = 3_600_000L

    WalletCheckoutStore store
    WalletCheckout checkout

    @Override
    PerformResult perform(CronJobModel job) {
        boolean all = true
        store.forgotten(System.currentTimeMillis() - FORGOTTEN_AFTER).each { PK pk ->
            try {
                all &= checkout.release(pk)
            } catch (RuntimeException e) {
                all = false
                LOG.error('Could not release a forgotten hold', e)
            }
        }
        return new PerformResult(all ? CronJobResult.SUCCESS : CronJobResult.ERROR, CronJobStatus.FINISHED)
    }
}
