# Easy Apple Pay

Offers Apple Pay in the storefront: on the payment page, and as "Buy with Apple Pay" on the product page and in the cart. [easywallets](../easywallets/README.md) does the work.

## Install

1. Set up and install [easywallets](../easywallets/README.md).
2. Install this extension, as the [main README](../README.md) says.
3. Add the library [@amitpanwar/easy-apple-pay-sap](https://github.com/panwar-amit/spartacus-libraries/tree/main/projects/easy-apple-pay) to the storefront.

## Try it

You need an Apple device with a card in the wallet, and **a public HTTPS address that is registered at Stripe**. Apple Pay does not work on `localhost`. You need no Apple Developer account: Stripe does that part. With the test keys of Stripe, use a normal card: nothing is taken.

## Settings

All are optional, in `hybris/config/local.properties` or, in SAP Commerce Cloud, in the Cloud Portal.

```properties
# The sites that offer Apple Pay. All sites if you say nothing
easyapplepay.sites=electronics-spa,apparel-uk-spa
# false leaves Apple Pay on the payment page only
easyapplepay.express=true
```

## Uninstall

The storefront no longer offers Apple Pay. Orders that were paid with it go on as before, as long as `easywallets` is installed.
