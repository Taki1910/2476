# ADR-0050 — Delivery estimates and branch availability

2026-12-13 · ACCEPTED for Wave 4

## Two-level addresses

New addresses use province and ward. V58 adds 34 province routing keys and
3,321 wards. The existing district field carries VN plus the two-digit province
code for these entries. Omit this grouping from the canonical address.
Existing district and demo ward codes remain valid for old drafts and orders.
No guessing or automatic remapping of a legacy ward. Re-selecting a current
ward invalidates the previous quote. Historical order labels are unchanged.

Source: [Địa Chỉ Việt](https://diachiviet.com/du-lieu-mo/), Vietnamese
administrative units, [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).
The [source dataset](https://github.com/HuyChuong/vietnam-administrative-units)
includes amendments through 2026-09-20. V58 retains Vietnamese labels and
codes only, adds compatibility keys and converts CSV to SQL Server inserts.
It is a versioned snapshot, not a live address validation service.

| Source file | SHA-256 |
| --- | --- |
| data/tinh.csv | 2BDA02D41F3DD0613FD59B906480F03AD72797F684C25BB97497A980DB82A506 |
| data/xa.csv | 33F8810314511FD0996A569FD3A21C1CBDC668DCBEBDEC63C038F188CCE1E618 |

## Delivery estimates

Extend ADR-0031 and ADR-0043. Use the authoritative shipping zone selected
for the guest estimate or signed-in quote. LOCAL_CORE and LOCAL_OUTER are
local delivery (1–2 days), INTER_PROVINCE is 3–5 days. Omit the estimate
for pickup or an unknown zone. The range is indicative and has no effect
on eligibility, pricing, quote expiry or historical order amounts.

Demo profile only: new Hà Nội destinations use LOCAL_CORE at 30,000 VND.
Other new destinations use INTER_PROVINCE at 45,000 VND. Preserve existing
rules including legacy Đông Anh at 40,000 VND. Outside demo, operators
publish the applicable rates. Missing coverage remains an explicit error.

## Public pickup availability

Apply migrations through V60 before serving traffic. Only enabled locations
explicitly opted into org_location.show_branch_stock contribute. Enable it
only on public sales floors. Branches without such locations are omitted.
Set org_branch.opens_at and closes_at as whole-minute local times in
Asia/Ho_Chi_Minh, default 09:00–21:00 daily. Closing time is exclusive.

GET /api/v1/storefront/products/{productId}/variants/{variantId}/branches
returns public branch ID, name, availability, opening times, openNow and
preparationMinutes. Show 30–60 minutes only when available, open and the full
window fits before closing. The response is uncached. The order flow still
checks current basket availability under the existing reservation protocol.

## Acceptance

Check guest and signed-in estimates against the same rule. Preserve old
address codes and snapshots, published fee precedence, and invalid location
errors. Public product availability must be variant-specific, omit stock
counts and warehouses, and never reserve stock. Revalidate at checkout.
Verify mobile and desktop, both locales, and a stale selection response.
