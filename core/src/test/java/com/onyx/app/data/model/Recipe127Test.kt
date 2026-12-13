package com.onyx.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.3.127 — recipes: unit conversion both ways with a cook's rounding, the
 * cooking-mode reading of steps (timers, the ingredients a step uses), and
 * ```recipe blocks, the card's own JSON or a page's schema.org Recipe.
 */
class Recipe127Test {

    private fun recipe(
        ingredients: List<ReplyCard.Recipe.Ingredient>,
        steps: List<String> = emptyList(),
    ) = ReplyCard.Recipe(title = "Test", ingredients = ingredients, steps = steps)

    private fun ingredient(amount: Double?, unit: String?, name: String, upTo: Double? = null) =
        ReplyCard.Recipe.Ingredient(amount = amount, upTo = upTo, unit = unit, name = name)

    // MARK: RecipeUnits

    @Test
    fun `the system is read off the amounts and the oven`() {
        assertEquals(
            RecipeUnits.Units.US,
            RecipeUnits.unitsOf(recipe(listOf(ingredient(2.0, "cups", "flour")))),
        )
        assertEquals(
            RecipeUnits.Units.METRIC,
            RecipeUnits.unitsOf(recipe(listOf(ingredient(250.0, "g", "flour")))),
        )
        assertEquals(
            RecipeUnits.Units.US,
            RecipeUnits.unitsOf(recipe(emptyList(), listOf("Heat to 350°F."))),
        )
        assertNull(RecipeUnits.unitsOf(recipe(listOf(ingredient(2.0, null, "eggs")))))
    }

    @Test
    fun `cups become millilitres and grams become ounces, rounded as a cook measures`() {
        val flour = RecipeUnits.converted(ingredient(1.0, "cup", "milk"), 1.0, RecipeUnits.Units.METRIC)
        assertEquals("ml", flour.unit)
        assertEquals(240.0, flour.amount!!, 0.001)
        val butter = RecipeUnits.converted(ingredient(100.0, "g", "butter"), 1.0, RecipeUnits.Units.US)
        assertEquals("oz", butter.unit)
        assertEquals(3.5, butter.amount!!, 0.001)
        val water = RecipeUnits.converted(ingredient(1500.0, "ml", "water"), 1.0, RecipeUnits.Units.US)
        assertEquals("cup", water.unit)
        assertEquals(6.25, water.amount!!, 0.001)
    }

    @Test
    fun `a range keeps one unit and spoons stay spoons`() {
        val ranged = RecipeUnits.converted(ingredient(1.0, "cup", "stock", upTo = 2.0), 1.0, RecipeUnits.Units.METRIC)
        assertEquals("ml", ranged.unit)
        assertEquals(470.0, ranged.upTo!!, 0.001)
        val spoon = RecipeUnits.converted(ingredient(2.0, "tbsp", "oil"), 2.0, RecipeUnits.Units.METRIC)
        assertEquals("tbsp", spoon.unit)
        assertEquals(4.0, spoon.amount!!, 0.001)
    }

    @Test
    fun `steps convert their oven heat, pans and amounts`() {
        assertEquals(
            "Bake at 175°C in a 23 cm pan.",
            RecipeUnits.convertedStep("Bake at 350°F in a 9-inch pan.", RecipeUnits.Units.METRIC),
        )
        assertEquals(
            "Heat to 350°F.",
            RecipeUnits.convertedStep("Heat to 180°C.", RecipeUnits.Units.US),
        )
        assertTrue(
            RecipeUnits.convertedStep("Add 2 cups of stock.", RecipeUnits.Units.METRIC)
                .contains("ml"),
        )
        assertEquals(
            "Stir 5 minutes.",
            RecipeUnits.convertedStep("Stir 5 minutes.", RecipeUnits.Units.METRIC),
        )
    }

    // MARK: CookingSteps

    @Test
    fun `timers are read out of a step, ranges at their low end`() {
        val timers = CookingSteps.timers("Simmer 10 minutes, then bake 25–30 min.")
        assertEquals(2, timers.size)
        assertEquals(600.0, timers[0].seconds, 0.001)
        assertEquals(1500.0, timers[1].seconds, 0.001)
        assertEquals("25–30 min", timers[1].said)
    }

    @Test
    fun `an hour and its minutes are one timer, and half an hour is not two`() {
        val merged = CookingSteps.timers("Rest 1 hour 30 minutes.")
        assertEquals(1, merged.size)
        assertEquals(5400.0, merged[0].seconds, 0.001)
        val half = CookingSteps.timers("Wait half an hour.")
        assertEquals(1, half.size)
        assertEquals(1800.0, half[0].seconds, 0.001)
        assertEquals(3600.0, CookingSteps.timers("Chill for an hour.")[0].seconds, 0.001)
    }

    @Test
    fun `amounts and temperatures are not timers`() {
        assertTrue(CookingSteps.timers("Add 2 medium onions and heat to 180 degrees.").isEmpty())
        assertTrue(CookingSteps.timers("Fry 30 seconds.")[0].seconds == 30.0)
    }

    @Test
    fun `a step names the ingredients it uses, by their head word`() {
        val names = listOf("1 large onion, diced", "2 cups all-purpose flour", "red pepper flakes", "black pepper")
        assertEquals(listOf(0, 1), CookingSteps.uses("Add the onions and the flour.", names))
        // « pepper flakes » belongs to the flakes, not to the black pepper.
        assertEquals(listOf(2), CookingSteps.uses("Sprinkle pepper flakes.", names))
        assertEquals("onion", CookingSteps.headOf("1 large onion, diced"))
        assertEquals("tomato", CookingSteps.headOf("diced tomatoes (14 oz)"))
        assertEquals("basil", CookingSteps.headOf("basil leaves"))
    }

    // MARK: RecipeBlock

    @Test
    fun `a recipe block of the card's own json draws`() {
        val card = RecipeBlock.card(
            """{"title":"Soup","servings":4,"ingredients":["2 cups stock","1 onion"],"steps":["Boil 10 minutes."]}""",
        )
        assertNotNull(card)
        assertEquals("Soup", card!!.title)
        assertEquals(4, card.servings)
        assertEquals(2, card.ingredients.size)
    }

    @Test
    fun `a schema org recipe is mapped onto the card`() {
        val card = RecipeBlock.card(
            """
            {"@type":"Recipe","name":"Cake","recipeYield":"8 servings",
             "recipeIngredient":["200 g flour","2 eggs"],
             "recipeInstructions":[{"@type":"HowToStep","text":"Mix."},{"@type":"HowToStep","text":"Bake."}],
             "author":{"name":"Ada"}}
            """.trimIndent(),
        )!!
        assertEquals("Cake", card.title)
        assertEquals(8, card.servings)
        assertEquals(listOf("Mix.", "Bake."), card.steps)
        assertEquals("Ada", card.source)
    }

    @Test
    fun `a recipe in a graph is found, and other json is not a recipe`() {
        val card = RecipeBlock.card(
            """{"@graph":[{"@type":"WebPage","name":"x"},{"@type":"Recipe","name":"Pie","recipeIngredient":["1 apple"],"recipeInstructions":["Bake."]}]}""",
        )
        assertEquals("Pie", card?.title)
        assertNull(RecipeBlock.card("""{"@type":"WebPage","name":"x"}"""))
        assertNull(RecipeBlock.card("""{"hello":"world"}"""))
    }
}
