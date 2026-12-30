package com.github.panwaramit.easy.wallets

import com.github.panwaramit.easy.wallets.models.EasyWalletCheckoutModel
import de.hybris.platform.core.PK
import de.hybris.platform.servicelayer.exceptions.ModelSavingException
import de.hybris.platform.servicelayer.model.ModelService
import de.hybris.platform.servicelayer.search.FlexibleSearchQuery
import de.hybris.platform.servicelayer.search.FlexibleSearchService
import de.hybris.platform.tx.Transaction
import de.hybris.platform.tx.TransactionBody
import de.hybris.platform.util.Config
import de.hybris.platform.util.Utilities
import groovy.transform.CompileStatic
import jakarta.annotation.Resource
import org.springframework.jdbc.core.JdbcTemplate

import java.util.function.Function

/** One row for each cart that somebody pays with a wallet. A unique index and row locks make sure that a cart becomes one order. */
@CompileStatic
class WalletCheckoutStore {

    @Resource
    ModelService modelService

    @Resource
    FlexibleSearchService flexibleSearchService

    @Resource
    JdbcTemplate jdbcTemplate

    EasyWalletCheckoutModel find(String cartGuid) {
        PK pk = pk('{cartGuid}=?v', [v: cartGuid] as Map<String, Object>)
        return pk == null ? null : load(pk)
    }

    /** Finds or creates the row, and runs the work while nobody else can change it. All is saved, or nothing. */
    def <T> T locked(String cartGuid, Function<EasyWalletCheckoutModel, T> work) {
        PK pk = pk('{cartGuid}=?v', [v: cartGuid] as Map<String, Object>) ?: create(cartGuid)
        return locked(pk, work)
    }

    def <T> T locked(PK pk, Function<EasyWalletCheckoutModel, T> work) {
        return (T) Transaction.current().execute(new TransactionBody() {
            @Override
            Object execute() {
                // An update that changes nothing takes the row lock on every database. SAP's own lock call does not work on HSQLDB.
                int rows = jdbcTemplate.update('UPDATE ' + Config.getString('db.tableprefix', '') +
                        'easywalletcheckouts SET hjmpTS = hjmpTS WHERE PK = ?', pk.longValue)
                if (rows != 1) {
                    throw new IllegalStateException('The wallet checkout is gone')
                }
                return work.apply(load(pk))
            }
        })
    }

    /** Holds without an order that nobody touched since then. */
    List<PK> forgotten(long before) {
        return search('{checkoutStatus} IN (?states) AND {changedAt}<?before',
                [states: [WalletCheckout.HOLDING, WalletCheckout.HELD, WalletCheckout.RELEASING], before: before] as Map<String, Object>)
    }

    private PK create(String cartGuid) {
        EasyWalletCheckoutModel model = modelService.create(EasyWalletCheckoutModel)
        model.setCartGuid(cartGuid)
        model.setCheckoutStatus(WalletCheckout.OPEN)
        model.setAttempt(1)
        model.setChangedAt(System.currentTimeMillis())
        try {
            modelService.save(model)
            return model.pk
        } catch (ModelSavingException e) {
            modelService.detach(model)
            PK other = pk('{cartGuid}=?v', [v: cartGuid] as Map<String, Object>) // a second request was faster
            if (other == null) {
                throw e
            }
            return other
        }
    }

    private EasyWalletCheckoutModel load(PK pk) {
        Utilities.invalidateCache(pk)
        EasyWalletCheckoutModel model = modelService.<EasyWalletCheckoutModel> get(pk)
        modelService.refresh(model)
        return model
    }

    private PK pk(String where, Map<String, Object> values) {
        List<PK> found = search(where, values)
        return found.isEmpty() ? null : found.get(0)
    }

    private List<PK> search(String where, Map<String, Object> values) {
        FlexibleSearchQuery query = new FlexibleSearchQuery('SELECT {pk} FROM {EasyWalletCheckout} WHERE ' + where, values)
        query.resultClassList = [PK] as List<Class<?>>
        query.disableCaching = true
        query.disableSearchRestrictions = true
        return flexibleSearchService.<PK> search(query).result
    }
}
