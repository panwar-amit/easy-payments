# Easy Wallets

What Google Pay and Apple Pay have in common. Alone it offers nothing: install [easygooglepay](../easygooglepay/README.md) or [easyapplepay](../easyapplepay/README.md) too.

| When | It does |
|---|---|
| The customer places the order | Puts the money on hold at Stripe. Only then there is an order |
| The bank asks for a check | Lets the storefront show it, and goes on afterwards |
| The order is shipped | Takes the money |
| The order is cancelled | Releases the hold |
| A return is accepted | Pays back |
| A customer goes away in the middle | Releases the hold after an hour (cron job `easyWalletForgottenHoldsCronJob`, every 10 minutes) |

Orders with another payment are left to SAP's own steps. If an answer from Stripe is lost, the result is "unknown", never "no", and each step can be repeated without paying twice.

## Install

**1. Get the keys** in the [Stripe Dashboard](https://dashboard.stripe.com/apikeys), and set them in `hybris/config/local.properties`. Then restart. In SAP Commerce Cloud: Cloud Portal, properties of the environment.

```properties
easywallets.stripe.secretKey=<secret, never commit>
easywallets.stripe.publishableKey=<publishable key>
easywallets.stripe.country=US
```

Start with the test keys (`sk_test_`, `pk_test_`). With them, no money moves, even with a real card in the wallet. The country is the one of your Stripe account.

> **Never commit the secret key**, and do not set it in [easy.properties](src/main/resources/easy.properties): the repository is public, and a value there would replace yours.

**2. Register your domains** in the Stripe Dashboard, under Settings, [Payment method domains](https://dashboard.stripe.com/settings/payment_method_domains): each address where customers see a wallet. Test and live mode have lists of their own.

**3. Install** this extension, then the one of each wallet, as the [main README](../README.md) says. It needs SAP Order Management (`warehousing`, `yacceleratorordermanagement`).

## Good to know

- The shop takes Visa, Mastercard and American Express from a wallet. SAP Commerce has no name for the others.
- A product that the customer wants to pick up in a store cannot be bought with "Buy with". The normal checkout can do it.
- The storefront must use HTTPS.

## Services

Under `/occ/v2/{baseSiteId}`. Whose cart it is, SAP Commerce checks as for every cart.

| Service | Does |
|---|---|
| `GET /easy/wallets` | The wallets of the site, and what the browser needs for Stripe |
| `GET /users/{userId}/carts/{cartId}/easy/wallets/cart` | Total and currency |
| `POST …/easy/wallets/select` | The customer chose the wallet on the payment page. No money moves |
| `POST …/easy/wallets/delivery` | "Buy with": takes the address, and gives back delivery modes and the new total |
| `POST …/easy/wallets/order` | Puts the money on hold and places the order. Can be repeated |
| `POST /easy/wallets/placed` | Which order a cart became |

A problem comes as `{"code": "...", "message": "..."}`.

## Uninstall

Uninstall the wallets first, then this extension. SAP's own steps are back at once. **Money of open orders is then not taken, released or paid back by SAP Commerce.** Finish these orders first.
