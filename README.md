# Easy Payments

Google Pay and Apple Pay for SAP Commerce, next to the payment by card that the shop has. The money goes through [Stripe](https://stripe.com). The extensions use the [Easy Extension Framework](https://sap.github.io/easy-extension-framework), so you install and update them in a running system, **without a build or a new deployment**.

| Extension | Does | Library for the storefront |
|---|---|---|
| [easygooglepay](easygooglepay/README.md) | Offers Google Pay | [@amitpanwar/easy-google-pay-sap](https://github.com/panwar-amit/spartacus-libraries/tree/main/projects/easy-google-pay) |
| [easyapplepay](easyapplepay/README.md) | Offers Apple Pay | [@amitpanwar/easy-apple-pay-sap](https://github.com/panwar-amit/spartacus-libraries/tree/main/projects/easy-apple-pay) |
| [easywallets](easywallets/README.md) | What both need: the payment, the order, and the money afterwards | |

Customers can use a wallet in two ways:

- **On the payment page.** They choose the card in the wallet, and place the order on the review page as always.
- **"Buy with"**, on the product page and in the cart. Address, name, e-mail address and phone number come from the wallet. Approving there places the order. A customer who is not signed in gets a guest order: the e-mail address from the wallet never signs anybody in.

## Add this repository to SAP Commerce

You need SAP Commerce 2211 with OCC and with a version of the Easy Extension Framework that has the issues [574](https://github.com/SAP/easy-extension-framework/issues/574), [575](https://github.com/SAP/easy-extension-framework/issues/575), [576](https://github.com/SAP/easy-extension-framework/issues/576), [577](https://github.com/SAP/easy-extension-framework/issues/577), [578](https://github.com/SAP/easy-extension-framework/issues/578) and [580](https://github.com/SAP/easy-extension-framework/issues/580). Import this ImpEx in the administration console, or create the same entry in Backoffice under Easy Repositories:

```
INSERT_UPDATE EasyGitRepository; code[unique = true]; name         ; url                                                ; branch
                               ; easy-payments      ; Easy Payments; https://github.com/panwar-amit/easy-payments.git ; main
```

[Update the repository](https://sap.github.io/easy-extension-framework/latest/updating-the-repository/). Then [install](https://sap.github.io/easy-extension-framework/latest/installing-an-easy-extension/) `easywallets` first, and after it what you want to offer.

An installation runs in the background. Backoffice shows how it ends. In a cluster, one node needs the node group `integration`. Without it the framework skips the ImpEx of an extension. For one node: `cluster.node.groups=integration`.

Before that, set the keys of Stripe, as [easywallets](easywallets/README.md) says.

## Build and test

The repository is a Gradle project with the [easy-gradle-plugin](https://plugins.gradle.org/plugin/io.github.yannickrobin.easy-gradle-plugin). You need Java 21 and a local SAP Commerce that is built and has the Easy Extension Framework. It does not have to run.

Say once where it is, in `~/.gradle/gradle.properties`. More settings are comments in [gradle.properties](gradle.properties). **Never commit a key.**

```properties
sap.commerce.easy.platform.home=/path/to/hybris
```

```bash
./gradlew build
```

These tests run outside SAP Commerce. The scripts in [checks](checks) prove the rest, with a running shop and Stripe's test mode. **They place real test orders: only for a shop on your own computer.**

| Script | Proves |
|---|---|
| `checks/check_shop.py` | Selecting, "Buy with", lost answers, two clicks at once, declined cards, a check by the bank |
| `checks/check_after_order.py` | Shipped, returned, cancelled and forgotten: the money is taken, paid back or released |

## Licence

[Apache 2.0](LICENSE)
