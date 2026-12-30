import com.github.panwaramit.easy.wallets.Wallet

logger.info "[${extension.id}] registering beans"

easyCoreBeans {
    easyapplepayWallet(Wallet) {
        id = 'apple_pay'
        name = 'Apple Pay'
        prefix = 'easyapplepay'
    }
    addToList('easyWalletSettings.wallets', 'easyapplepayWallet')
}

logger.info "[${extension.id}] beans registered"
