# Easy Google Pay

Offers Google Pay in the storefront: on the payment page, and as "Buy with Google Pay" on the product page and in the cart. [easywallets](../easywallets/README.md) does the work.

## Install

1. Set up and install [easywallets](../easywallets/README.md).
2. Install this extension, as the [main README](../README.md) says.
3. Add the library [@amitpanwar/easy-google-pay-sap](https://github.com/panwar-amit/spartacus-libraries/tree/main/projects/easy-google-pay) to the storefront.

## Try it

You need HTTPS, and a browser with a Google account that has a card. With the test keys of Stripe, use a normal card: nothing is taken. **No button?** Then the browser has no card for Google Pay, or the domain is not registered at Stripe.

## Settings

All are optional, in `hybris/config/local.properties` or, in SAP Commerce Cloud, in the Cloud Portal.

```properties
# The sites that offer Google Pay. All sites if you say nothing
easygooglepay.sites=electronics-spa,apparel-uk-spa
# false leaves Google Pay on the payment page only
easygooglepay.express=true
```

## Uninstall

The storefront no longer offers Google Pay. Orders that were paid with it go on as before, as long as `easywallets` is installed.
