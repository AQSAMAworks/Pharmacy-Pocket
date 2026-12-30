# Craft brief: Pharmacy Pocket

Facts below were checked on 2026-12-30 on branch `claude/sweet-gates-ouzjt7`.

## Jobs, by how often

1. **What does this cost?** At the counter, a customer waiting, one hand. Search, read the price, done.
2. **The price changed.** Hold the card, type the new one.
3. **An invoice arrived.** Weekly, dozens of rows, on paper. It should reach the shelf without typing it. The owner keeps two or three lists: the invoice
   becomes a new one, gets its selling prices there, and is then moved into an older list. What is unavailable or repriced is replaced or removed there.
4. **What needs me?** Things expiring, out of stock, without a price, purchases left half done.
5. **Move the data.** To an agent, to a colleague, to a new phone.

The person reads Arabic and English mixed in one line; the interface is English.

## Structure

- **Medicines is the app.** Under the thumb there is only what is used while a customer waits: categories, a wide search with the camera in it, and add.
- **Purchases** happen about weekly, sitting down. They are a screen of their own behind the receipt icon at the top, whose number says how many are unfinished,
  and the first row of the side menu. They were a tab in the bottom bar at first; the owner found that place unsuitable (2026-12-30).
- The sidebar holds what is rare or needs attention: lists, paste, backups, Trash, settings.
- A purchase is a document with its photos, never a kind of medicine list. It feeds a list through one reviewed, undoable step.
- A card answers job 1. Every fact has a fixed place in a grid, label above number, so the eye goes down one column. A wrapping line of facts was tried and
  rejected: the owner read the older two-column card faster (2026-12-30). Rare actions sit behind hold or the ⋮ button.
- An invoice's list offers its next two steps on top: set prices one after another, then move all.

## Decisions

- **Sharing format:** plain text in a table, not JSON. It survives chat apps, an agent writes it reliably, and a person can correct it by eye.
- **The printed total is evidence.** The app points at differences and never corrects the paper.
- **Bonus units** join the stock; spreading their value over the cost is a choice, off by default.
- **A purchase never changes a selling price by itself.** While adding one, each row shows price and profit, and tapping it changes the price then,
  with a suggestion that keeps the old margin.
- **Expiry:** the earlier date stays while older packs are there or were never counted. The row says which date wins.
- **Colour:** red is for what is past, this month, or loses money. Amber is for soon. Nothing else is coloured to be noticed.
- **Themes** change the ground and the accent, never category, amber or red. All meet 4.5:1. The owner asked for them (2026-12-30).
- **The price has its colour.** The pack price is the only number in the theme's accent, so the eye lands on it. Tapping it opens the medicine like the rest of the
  card; an invisible edit button under the largest number was removed. A cost never stands beside a selling price.
- **The dot on the menu** means packs on the shelf that are past their date or will be this month. Everything else waits in the menu without a mark.
- **Two currencies never mix silently.** Adding waits for the person to say both names mean the same money.
- **A purchase becomes a new list by default**, because that is how the owner works (2026-12-30). Adding straight to an older list is one tap away.
- **Moving many** updates what the other list already has instead of making a second copy, and says every change first.
- **Merging** keeps what the destination knows about its own packs. Stock is added together only when the source leaves.
- **Strip price:** computed until written.
- **Price history** is recorded by storage, not by screens.

## Moved or replaced

- Holding the Medicines tab for All, Favourites or Expiring went away with the tab. Favourites is the star beside the categories, the rest is in the side menu.
- One-tap edit and camera on each card moved to hold/⋮. Floating buttons became the dock. Trash moved out of Notes in the editor to ⋮.

## Awaiting the owner's verdict

- The new card grid, the place of Purchases, the themes, going through prices one by one, the feel of holding a card, the new detail screen, and the camera-to-agent trip on a real phone.
