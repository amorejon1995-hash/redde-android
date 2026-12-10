package com.onyx.app.data.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Les 19 cartes ajoutées en 1.3.103 (R2), lues depuis des charges utiles aux formes du plugin
 * redde-push (`cards.py`, `SHAPES` et `check`) : le même JSON que l'agent envoie par `redde_show`.
 * Pour chaque genre : l'analyse, les champs qui comptent, sa clé et s'il se répond.
 */
class ReplyCardsNewTypesTest {

    private fun parse(text: String) = ReplyCards.parse(Json.parseToJsonElement(text.trimIndent()))

    private fun card(text: String): ReplyCard = parse("""{"cards": [$text]}""").single()

    @Test
    fun `l outil du plugin s appelle redde_show`() {
        val one = """{"type": "places", "places": ["A"]}"""
        assertNotNull(ReplyCards.cards(fromCall = "redde_show", args = Json.parseToJsonElement(one)))
        // L'ancien nom reste lu (les conversations déjà enregistrées).
        assertNotNull(ReplyCards.cards(fromCall = "onyx_show", args = Json.parseToJsonElement(one)))
        assertNull(ReplyCards.cards(fromCall = "web_search", args = Json.parseToJsonElement(one)))
        assertTrue(ReplyCards.carriesCards("redde_show"))
        assertTrue(ReplyCards.carriesCards("request_secret"))
        assertFalse(ReplyCards.carriesCards("terminal"))
    }

    @Test
    fun `purchase, le choix d abord`() {
        val purchase = card(
            """
            {"type": "purchase", "title": "A quiet drill", "usual_price": 129,
             "items": [{"name": "DeWalt DCD771", "brand": "DeWalt", "price": 99, "currency": "USD", "was_price": 129,
                        "rating": 4.7, "reviews": 2314, "retailer": "Home Depot", "pick": true, "why": "Brushless and light",
                        "pros": ["Light"], "cons": ["One battery"], "specs": {"Volts": "20V"}},
                       {"name": "Ryobi P215", "price": "79.99", "retailer": "Home Depot"}]}
            """,
        ) as ReplyCard.Purchase
        assertEquals("A quiet drill", purchase.title)
        assertEquals(2, purchase.items.size)
        val lead = purchase.items[purchase.lead]
        assertEquals("DeWalt DCD771", lead.name)
        assertTrue(lead.pick)
        assertEquals(99.0, lead.price!!, 0.0)
        assertEquals(129.0, lead.wasPrice!!, 0.0)
        assertEquals(4.7, lead.rating!!, 0.0)
        assertEquals(2314, lead.reviews)
        assertEquals(129.0, purchase.usual!!, 0.0)
        assertTrue(purchase.answerable)
        // La clé est l'empreinte FNV-1a (base 36) du texte « purchase|titre|noms » : stable, non vide.
        assertTrue(purchase.key.isNotEmpty())
        assertEquals(purchase.key, (card(
            """
            {"type": "purchase", "title": "A quiet drill",
             "items": [{"name": "DeWalt DCD771", "price": 99}, {"name": "Ryobi P215", "price": 79}]}
            """,
        ) as ReplyCard.Purchase).key)
    }

    @Test
    fun `home, ses appareils et leurs genres`() {
        val home = card(
            """
            {"type": "home", "title": "Living room",
             "devices": [{"name": "Ceiling light", "area": "Living room", "kind": "light", "state": "on", "brightness": 80, "entity": "light.living_room"},
                         {"name": "Garage door", "kind": "cover", "state": "closed", "entity": "cover.garage"},
                         {"name": "Thermostat", "domain": "climate", "state": "heat", "temperature": 21.5, "target": 22, "unit": "°C"}]}
            """,
        ) as ReplyCard.Home
        assertEquals(3, home.devices.size)
        assertEquals(ReplyCard.Home.Device.Kind.LIGHT, home.devices[0].kind)
        assertTrue(home.devices[0].isOn)
        assertEquals(80, home.devices[0].brightness)
        assertEquals(ReplyCard.Home.Device.Kind.COVER, home.devices[1].kind)
        assertTrue(home.devices[1].risky)
        assertEquals(ReplyCard.Home.Device.Kind.CLIMATE, home.devices[2].kind)
        assertEquals(21.5, home.devices[2].temperature!!, 0.0)
        assertTrue(home.answerable)
    }

    @Test
    fun `reminder, pose ou pas`() {
        val set = card(
            """
            {"type": "reminder", "title": "Call the dentist", "kind": "reminder", "at": "2026-12-10T15:45:00-05:00",
             "where": "Reminders", "id": "rem-42"}
            """,
        ) as ReplyCard.Reminder
        assertTrue(set.isSet)
        assertEquals("rem-42", set.id)
        assertNotNull(set.at)
        val bare = card("""{"type": "reminder", "title": "Water the plants", "at": "2026-12-10T09:00:00-05:00"}""") as ReplyCard.Reminder
        assertFalse(bare.isSet)
        assertTrue(set.answerable)
    }

    @Test
    fun `compare, ses lignes et son verdict`() {
        val compare = card(
            """
            {"type": "compare", "title": "Two drills", "verdict": "For you: B, mostly for battery", "pick": 1,
             "options": [{"title": "Drill A", "pros": ["Cheap"], "cons": ["Heavy"]}, {"title": "Drill B"}],
             "rows": [{"criterion": "Battery", "values": ["2 Ah", "4 Ah"], "best": 1},
                      {"criterion": "Weight", "values": ["3 lb", "2.6 lb"]}]}
            """,
        ) as ReplyCard.Comparison
        assertEquals(listOf("Drill A", "Drill B"), compare.options.map { it.name })
        assertEquals(1, compare.pick)
        assertEquals(2, compare.rows.size)
        assertEquals(1, compare.rows[0].best)
        assertFalse(compare.answerable)
    }

    @Test
    fun `score, le gagnant marque`() {
        val scores = card(
            """
            {"type": "score", "note": "Last night",
             "games": [{"league": "NBA", "status": "final",
                        "home": {"name": "Orlando Magic", "short": "ORL", "color": "#0077c0", "score": 112, "record": "15-9"},
                        "away": {"name": "Miami Heat", "short": "MIA", "score": 104}}]}
            """,
        ) as ReplyCard.Scores
        val game = scores.games.single()
        assertEquals(ReplyCard.Scores.Game.Status.FINAL, game.status)
        assertEquals(112, game.home.score)
        assertEquals("ORL", game.home.mark)
        assertEquals(ReplyCard.Scores.Team.Side.HOME, game.winner)
        assertTrue(scores.answerable)
    }

    @Test
    fun `recipe, ses ingredients lus en quantites`() {
        val recipe = card(
            """
            {"type": "recipe", "title": "Pancakes", "source": "example.com", "url": "https://example.com/pancakes",
             "prep": "10 min", "cook": "15 min", "servings": 4,
             "ingredients": ["1 1/2 cups flour", "2 eggs", {"amount": 0.5, "unit": "tsp", "name": "salt"}],
             "steps": ["Mix.", "Fry."]}
            """,
        ) as ReplyCard.Recipe
        assertEquals(4, recipe.servings)
        assertEquals(3, recipe.ingredients.size)
        assertEquals(1.5, recipe.ingredients[0].amount!!, 0.001)
        assertEquals("cups", recipe.ingredients[0].unit)
        assertEquals("flour", recipe.ingredients[0].name)
        assertEquals(2.0, recipe.ingredients[1].amount!!, 0.001)
        assertEquals("salt", recipe.ingredients[2].name)
        assertEquals(listOf("Mix.", "Fry."), recipe.steps)
        assertTrue(recipe.answerable)
    }

    @Test
    fun `delivery, ses etapes`() {
        val delivery = card(
            """
            {"type": "delivery", "title": "A box of screws", "from": "Home Depot", "carrier": "UPS",
             "tracking": "1Z999AA10123456784", "status": "Out for delivery", "expected": "2026-12-10",
             "history": [{"text": "Out for delivery", "place": "Fort Lauderdale, FL", "at": "2026-12-09T08:12:00-05:00"},
                         {"text": "Departed facility", "place": "Miami, FL", "at": "2026-12-08T22:40:00-05:00"}]}
            """,
        ) as ReplyCard.Delivery
        assertEquals(ReplyCard.Delivery.Stage.OUT_FOR_DELIVERY, delivery.stage)
        assertEquals("1Z999AA10123456784", delivery.tracking)
        assertEquals(2, delivery.events.size)
        assertTrue(delivery.answerable)
        val done = card("""{"type": "delivery", "title": "X", "status": "Delivered", "delivered": "2026-12-08T13:00:00-05:00"}""") as ReplyCard.Delivery
        assertEquals(ReplyCard.Delivery.Stage.DELIVERED, done.stage)
    }

    @Test
    fun `flight, ses jambes et leurs heures`() {
        val trip = card(
            """
            {"type": "flight", "title": "Home for Christmas", "confirmation": "XKCD42",
             "legs": [{"airline": "JetBlue", "number": "B6 1904", "status": "delayed", "seat": "14A",
                       "from": {"code": "FLL", "city": "Fort Lauderdale", "time": "2026-12-20T08:05:00-05:00"},
                       "to": {"code": "JFK", "city": "New York", "time": "2026-12-20T11:20:00-05:00", "new_time": "2026-12-20T12:05:00-05:00"}}]}
            """,
        ) as ReplyCard.Trip
        val leg = trip.legs.single()
        assertEquals("JetBlue", leg.airline)
        assertEquals(ReplyCard.Trip.Flight.Status.DELAYED, leg.status)
        assertEquals("FLL", leg.from.code)
        assertNotNull(leg.arrivesNew)
        assertEquals("XKCD42", trip.confirmation)
        assertTrue(trip.answerable)
    }

    @Test
    fun `show, le choix d abord`() {
        val shows = card(
            """
            {"type": "show", "title": "For tonight",
             "items": [{"title": "Donnie Brasco", "year": "1997", "format": "movie", "runtime": 127,
                        "ratings": [{"source": "IMDb", "value": "7.7/10"}], "pick": true},
                       {"title": "The Wire", "year": "2002-2008", "format": "series", "seasons": 5}]}
            """,
        ) as ReplyCard.Shows
        val lead = shows.items[shows.lead]
        assertEquals("Donnie Brasco", lead.name)
        assertEquals(127 * 60.0, lead.runtime!!, 0.0)
        assertEquals("7.7/10", lead.ratings.single().value)
        assertEquals(5, shows.items[1].seasons)
        assertTrue(shows.answerable)
    }

    @Test
    fun `conversion, les unites calculees sur le telephone`() {
        val units = card("""{"type": "conversion", "amount": 10, "from": "mi", "to": "km"}""") as ReplyCard.Conversion
        assertFalse(units.isCurrency)
        assertEquals(16.0934, units.convert(10.0)!!, 0.001)
        val money = card(
            """{"type": "conversion", "amount": 50, "from": "USD", "to": "EUR", "rate": 0.92, "as_of": "2026-12-09", "source": "ECB"}""",
        ) as ReplyCard.Conversion
        assertTrue(money.isCurrency)
        assertEquals(46.0, money.convert(50.0)!!, 0.001)
        assertFalse(money.answerable)
        val heat = card("""{"type": "conversion", "amount": 32, "from": "°F", "to": "°C"}""") as ReplyCard.Conversion
        assertEquals(0.0, heat.convert(32.0)!!, 0.001)
    }

    @Test
    fun `stock, ses cours`() {
        val quotes = card(
            """
            {"type": "stock", "note": "At the close",
             "items": [{"symbol": "AAPL", "name": "Apple", "price": 232.92, "currency": "USD", "change": 1.84, "percent": 0.8,
                        "as_of": "2026-12-09T16:00:00-05:00", "market": "Closed", "points": [230.1, 231.4, 232.92]}]}
            """,
        ) as ReplyCard.Quotes
        val quote = quotes.items.single()
        assertEquals("AAPL", quote.symbol)
        assertEquals(232.92, quote.price!!, 0.0)
        assertEquals(0.8, quote.percent!!, 0.0)
        assertEquals(3, quote.points.size)
        assertTrue(quotes.answerable)
    }

    @Test
    fun `agenda, groupee par jour`() {
        val agenda = card(
            """
            {"type": "agenda", "title": "This week", "date": "2026-12-10",
             "events": [{"title": "Dentist", "start": "2026-12-10T15:45:00-05:00", "end": "2026-12-10T16:30:00-05:00", "place": "Smile Studio"},
                        {"title": "Payday", "start": "2026-12-11", "all_day": true}]}
            """,
        ) as ReplyCard.Agenda
        assertEquals(2, agenda.byDay.size)
        assertEquals("Dentist", agenda.byDay[0].second.single().title)
        assertFalse(agenda.byDay[0].second.single().allDay)
        assertTrue(agenda.byDay[1].second.single().allDay)
        assertFalse(agenda.answerable)
    }

    @Test
    fun `inbox, ses piles`() {
        val inbox = card(
            """
            {"type": "inbox", "account": "amorejon1995@gmail.com", "title": "Your mail",
             "buckets": [{"bucket": "needs_reply", "count": 2,
                          "threads": [{"id": "t1", "from": "Terry", "subject": "Tomorrow's job", "summary": "Bring the ladder", "unread": true}]},
                         {"bucket": "receipts", "count": 5, "threads": []},
                         {"bucket": "unknown_pile", "count": 1, "threads": []}]}
            """,
        ) as ReplyCard.Inbox
        // Une pile inconnue est laissée de côté, comme le plugin la refuse.
        assertEquals(2, inbox.buckets.size)
        assertEquals("needs_reply", inbox.buckets[0].bucket)
        assertEquals(2, inbox.buckets[0].count)
        assertTrue(inbox.buckets[0].threads.single().unread)
        assertFalse(inbox.answerable)
    }

    @Test
    fun `review, un courriel dessine comme tel`() {
        val review = card(
            """
            {"type": "review", "title": "Email to Terry", "kind": "email", "action": "Send",
             "fields": [{"label": "To", "value": "Terry <terry@example.com>"}, {"label": "Subject", "value": "Tomorrow"},
                        {"label": "Message", "value": "I will be there at 8.", "long": true}]}
            """,
        ) as ReplyCard.Review
        assertEquals(ReplyCard.Review.Kind.EMAIL, review.shownKind)
        assertEquals(3, review.fields.size)
        assertNotNull(review.layout.to)
        assertNotNull(review.layout.subject)
        assertNotNull(review.layout.body)
        assertEquals("T", ReplyCard.Review.initials("Terry <terry@example.com>"))
        assertTrue(review.answerable)
    }

    @Test
    fun `choice, une ou plusieurs`() {
        val choice = card(
            """
            {"type": "choice", "title": "Which tea?", "multiple": true,
             "options": [{"title": "Green Tea", "detail": "Light"}, {"title": "Black"}, "Chamomile"]}
            """,
        ) as ReplyCard.Choice
        assertTrue(choice.multiple)
        assertEquals(listOf("Green Tea", "Black", "Chamomile"), choice.options.map { it.title })
        assertTrue(choice.answerable)
        assertTrue(choice.key.isNotEmpty())
        assertEquals(choice.key, (card(
            """
            {"type": "choice", "title": "Which tea?", "multiple": true,
             "options": [{"title": "Green Tea"}, {"title": "Black"}, "Chamomile"]}
            """,
        ) as ReplyCard.Choice).key)
    }

    @Test
    fun `checklist, ses sections a plat`() {
        val list = card(
            """
            {"type": "checklist", "title": "Packing", "verb": "packed",
             "sections": [{"title": "Clothes", "items": [{"text": "Shirts", "note": "×3"}, {"text": "Jacket", "done": true}]},
                         {"title": "Gear", "items": ["Charger"]}]}
            """,
        ) as ReplyCard.Checklist
        assertEquals(3, list.items.size)
        assertEquals(listOf("Clothes", "Clothes", "Gear"), list.items.map { it.section })
        assertEquals(2, list.sections.size)
        assertTrue(list.items[1].done)
        assertTrue(list.answerable)
    }

    @Test
    fun `form, ses champs et leurs genres`() {
        val form = card(
            """
            {"type": "form", "title": "Time off", "action": "Request",
             "fields": [{"label": "Day", "kind": "date", "required": true}, {"label": "Reason", "type": "long"},
                        {"label": "Half day", "kind": "toggle", "value": "no"},
                        {"label": "Team", "kind": "choice", "options": ["A", "B"]}]}
            """,
        ) as ReplyCard.Form
        assertEquals("Request", form.action)
        assertEquals(ReplyCard.Form.Entry.Kind.DATE, form.fields[0].kind)
        assertTrue(form.fields[0].required)
        assertEquals(ReplyCard.Form.Entry.Kind.LONG, form.fields[1].kind)
        assertEquals(ReplyCard.Form.Entry.Kind.TOGGLE, form.fields[2].kind)
        assertEquals(listOf("A", "B"), form.fields[3].options)
        assertTrue(form.answerable)
    }

    @Test
    fun `plan, maintenant ou plus tard`() {
        val plan = card(
            """
            {"type": "plan", "title": "Trip to Tampa",
             "actions": [{"title": "Book the hotel", "why": "Prices rise", "when": "now", "request": "Book the hotel", "picked": true},
                         {"title": "Remind me to pack", "when": "2026-12-19T09:00:00-05:00", "request": "Remind me to pack"}]}
            """,
        ) as ReplyCard.Plan
        assertEquals(2, plan.actions.size)
        assertNull(plan.actions[0].at)
        assertTrue(plan.actions[0].picked)
        assertNotNull(plan.actions[1].at)
        assertEquals("2026-12-19T09:00:00-05:00", plan.actions[1].when_)
        assertTrue(plan.answerable)
    }

    @Test
    fun `key, la demande du plugin seulement`() {
        val step = ToolActivity(
            id = "k1",
            name = "request_secret",
            status = ToolStatus.COMPLETED,
            output = """{"id": "req-7", "name": "GitHub token", "profile": "work", "why": "To push the release"}""",
        )
        val cards = ReplyCards.cards(from = step)!!
        val ask = cards.single() as ReplyCard.KeyAsk
        assertEquals("req-7", ask.id)
        assertEquals("GitHub token", ask.name)
        assertEquals("work", ask.profile)
        assertFalse(ask.answerable)
        // Refusée par le plugin : pas de carte.
        assertNull(ReplyCards.cards(from = step.copy(status = ToolStatus.FAILED)))
        // Sans identifiant dans la réponse : pas de carte non plus.
        assertNull(ReplyCards.cards(from = step.copy(output = """{"name": "GitHub token"}""")))
    }

    @Test
    fun `les cles sont stables et par genre`() {
        val a = card("""{"type": "choice", "title": "Tea?", "options": [{"title": "Green"}, {"title": "Black"}]}""")
        val b = card("""{"type": "choice", "title": "Tea?", "options": [{"title": "Green"}, {"title": "Black"}]}""")
        assertEquals(a.key, b.key)
        val other = card("""{"type": "choice", "title": "Coffee?", "options": [{"title": "Green"}, {"title": "Black"}]}""")
        assertTrue(a.key != other.key)
    }
}
