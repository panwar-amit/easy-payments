import com.github.panwaramit.easy.wallets.Wallet

logger.info "[${extension.id}] registering beans"

easyCoreBeans {
    easygooglepayWallet(Wallet) {
        id = 'google_pay'
        name = 'Google Pay'
        prefix = 'easygooglepay'
    }
    addToList('easyWalletSettings.wallets', 'easygooglepayWallet')
}

logger.info "[${extension.id}] beans registered"
