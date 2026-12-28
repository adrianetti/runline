package com.runline.app.ai

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LiveAiAdviceTest {
    private fun provider(
        vararg replies: String,
        onBody: (JSONObject) -> Unit = {},
    ): AnthropicProvider {
        val queue = ArrayDeque(replies.toList())
        return AnthropicProvider(
            AiTransport { _, _, _, sent, _ ->
                onBody(JSONObject(sent!!))
                AiHttpResponse(200, JSONObject().put("stop_reason", "end_turn").put("content", JSONArray().put(JSONObject().put("type", "text").put("text", queue.removeFirst()))).toString())
            },
        )
    }

    private val run =
        JSONObject()
            .put("activity_type", "run")
            .put("moving_seconds", 1380)
            .put("distance_km", 3.02)
            .put("average_pace_seconds_per_km", 457.0)
            .put("splits", JSONArray(listOf(466.3, 460.9, 441.6).mapIndexed { i, s -> JSONObject().put("number", i + 1).put("pace_seconds_per_km", s).put("is_full_kilometre", true) }))

    private fun data(vararg said: Pair<String, String>) =
        JSONObject().put("run", run).put(
            "coaching_context",
            JSONObject()
                .put("today", "2026-11-10")
                .put("runner_profile", JSONObject().put("self_reported_health_notes", "PRIVATE"))
                .put("recent_spoken_feedback", JSONArray(said.map { JSONObject().put("text", it.second).put("source", it.first).put("seconds_ago", 60) })),
        )

    private val kilometre = LiveCall(LiveTrigger.MOMENT, LiveMoment.KILOMETRE, LiveFocus.SPLIT_DETAIL, 7)
    private val third =
        LiveMilestone.of(
            com.runline.app.core.CoachCue
                .Kilometre(3, 457.0, splitPaceSeconds = 441.6, previousSplitPaceSeconds = 460.9),
        )

    @Test fun `only the chosen observation leaves the phone, and a milestone is asked for instantly`() {
        val bodies = mutableListOf<JSONObject>()
        val line =
            LiveAiAdvice.compose(
                provider("¡Tercer kilómetro en 7 minutos 22, y cada uno más rápido que el anterior!") { bodies += it },
                "fake-key",
                "claude-haiku-5-5",
                "Spanish",
                data("LOCAL" to "Ritmo estable."),
                kilometre,
                milestone = third,
            )!!
        assertEquals("moment/km:3", line.pointId)
        assertEquals("¡Tercer kilómetro en 7 minutos 22, y cada uno más rápido que el anterior!", line.text)
        val body = bodies.single()
        assertEquals("disabled", body.getJSONObject("thinking").getString("type"))
        assertEquals("medium", body.getJSONObject("output_config").getString("effort"))
        assertEquals(400, body.getInt("max_tokens"))
        assertFalse(body.has("temperature"))
        val input = JSONObject(body.getJSONArray("messages").getJSONObject(0).getString("content"))
        assertEquals(setOf("why_now", "point", "numbers", "hint", "intended_effort", "already_said", "avoid"), input.keys().asSequence().toSet())
        assertEquals("7 minutos 22", input.getJSONObject("numbers").getString("time_of_this_kilometre"))
        assertEquals("KILOMETRE", input.getJSONObject("why_now").getString("moment"))
        assertEquals("Ritmo estable.", input.getJSONArray("already_said").getJSONObject(0).getString("text"))
        assertFalse(body.toString().contains("PRIVATE"))
        assertFalse(body.toString().contains("splits"))
        assertTrue(body.getString("system").contains("Spanish as spoken in Spain"))
    }

    @Test fun `a check-in is given a moment to think`() {
        val bodies = mutableListOf<JSONObject>()
        val line =
            LiveAiAdvice.compose(
                provider("Your fastest kilometre today is the third, at 7 minutes 22.") { bodies += it },
                "fake-key",
                "claude-haiku-5-5",
                "English",
                data(),
                LiveCall(LiveTrigger.CADENCE, null, LiveFocus.MORALE, 4),
            )!!
        assertEquals("best/km:3", line.pointId)
        assertFalse(bodies.single().has("thinking"))
        assertEquals("low", bodies.single().getJSONObject("output_config").getString("effort"))
        assertEquals(2500, bodies.single().getInt("max_tokens"))
    }

    @Test fun `a custom model that rejects the quick options is asked again plainly`() {
        val bodies = mutableListOf<JSONObject>()
        val provider =
            AnthropicProvider(
                AiTransport { _, _, _, sent, _ ->
                    bodies += JSONObject(sent!!)
                    if (bodies.size == 1) {
                        AiHttpResponse(400, """{"error":{"type":"invalid_request_error"}}""")
                    } else {
                        AiHttpResponse(200, """{"stop_reason":"end_turn","content":[{"type":"text","text":"Lovely steady work, keep those shoulders loose."}]}""")
                    }
                },
            )
        assertEquals("Lovely steady work, keep those shoulders loose.", provider.quickMessage("fake-key", "claude-custom-1", "s", JSONObject(), 400))
        assertTrue(bodies[0].has("thinking"))
        assertFalse(bodies[1].has("thinking"))
        assertFalse(bodies[1].has("output_config"))
        assertEquals(1536, bodies[1].getInt("max_tokens"))
    }

    @Test fun `a figure the coach was not given is never spoken`() {
        val sent = mutableListOf<JSONObject>()
        val fixed =
            LiveAiAdvice.compose(
                provider("¡Tercer kilómetro en 7 minutos 12, el mejor!", "¡Tercer kilómetro en 7 minutos 22, qué bien!") {
                    sent += JSONObject(it.getJSONArray("messages").getJSONObject(0).getString("content"))
                },
                "fake-key",
                "claude-haiku-5-5",
                "Spanish",
                data(),
                kilometre,
                milestone = third,
            )!!
        assertEquals("¡Tercer kilómetro en 7 minutos 22, qué bien!", fixed.text)
        assertFalse(sent[0].has("rejected_draft"))
        assertTrue(sent[1].getJSONObject("rejected_draft").getString("problem").contains("12"))
        assertNull(LiveAiAdvice.compose(provider("Vas a 452 por kilómetro.", "Llevas 9 metros."), "fake-key", "claude-haiku-5-5", "Spanish", data(), kilometre, milestone = third))
        val point = LivePoint("x/y", "Kilometre 3 is done.", mapOf("time" to "7 minutos 22"))
        assertNull(LiveAiAdvice.figures("Kilómetro 3 en 7 minutos 22.", point))
        assertNotNull(LiveAiAdvice.figures("Kilómetro 3 en 7 minutos 23.", point))
        assertNull(LiveAiAdvice.figures("Hombros sueltos.", point))
    }

    @Test fun `wrong language, questions for the runner, leaked instructions and gendered address are sent back`() {
        assertNotNull(LiveAiAdvice.language("Lap ten's the fastest of the loop, so ask how the legs feel.", spanish = true))
        assertNull(LiveAiAdvice.language("Hombros sueltos y a disfrutar del parque.", spanish = true))
        assertNotNull(LiveAiAdvice.language("Hombros sueltos y a disfrutar del parque, que ya lo tienes.", spanish = false))
        assertNotNull(LiveAiAdvice.asks("¿Y qué tal esas piernas? Dime."))
        assertNotNull(LiveAiAdvice.asks("Tell me how that felt."))
        assertNull(LiveAiAdvice.asks("¿Podrías decir una frase entera sin quedarte sin aire?"))
        assertNotNull(LiveAiAdvice.leaks("Siente ese empuje. Usa solo las cifras permitidas: 7 minutos 2."))
        assertNull(LiveAiAdvice.leaks("Pasos cortos y ligeros."))
        assertNotNull(LiveAiAdvice.gendered("¡Meta conseguida, campeón!"))
        assertNotNull(LiveAiAdvice.gendered("Ese cambio es normal, tío."))
        assertNull(LiveAiAdvice.gendered("¡Meta conseguida! Qué carrera."))
        assertNotNull(LiveAiAdvice.gendered("Solo 200 metros, y vas a llegar alta y sonriendo."))
        assertNotNull(LiveAiAdvice.gendered("¡Kilómetro seis! Corre alta y mira al frente."))
        assertNotNull(LiveAiAdvice.gendered("Vuelta cinco en 6 minutos 59. Tranquila, es un tramo que pesa más."))
        assertNull(LiveAiAdvice.gendered("Ya queda poco. Termina alto, ligero y sonriendo."))
        assertNotNull(LiveAiAdvice.gendered("Ya queda poco. Termina alta, ligera y sonriendo."))
        assertNotNull(LiveAiAdvice.gendered("Hoy vas más tranquilo que la última vez."))
        assertNull(LiveAiAdvice.gendered("Vas algo más lento ahora. Suelta el aire del todo y acomódate."))
        assertNotNull(LiveAiAdvice.gendered("Estoy orgulloso de ti."))
        assertNotNull(LiveAiAdvice.gendered("Hoy vamos a por los 5 kilómetros, tranquilo y a tu ritmo."))
        assertNotNull(LiveAiAdvice.gendered("¡Kilómetro siete en 6 minutos 44! Me encanta verte así de contento."))
        assertNull(LiveAiAdvice.gendered("Cabeza alta y mira al frente."))
        assertNull(LiveAiAdvice.gendered("Mantén la espalda alta y la respiración tranquila."))
        assertNull(LiveAiAdvice.gendered("Con calma, que el ritmo es tuyo."))
        assertNotNull(LiveAiAdvice.feelings("A 5 minutos 59 por kilómetro. ¡Qué bien te sientes!"))
        assertNull(LiveAiAdvice.feelings("¿Te sientes capaz de mantener esto un buen rato más?"))
        assertNotNull(LiveAiAdvice.feelings("6 minutos 26 por kilómetro, más tranquilo que la media, y te sienta bien."))
        assertNotNull(LiveAiAdvice.language("Vamos, arrancamos suave y disfruta cada zancada. Wait, I must not add content beyond the point. The point says the run started.", spanish = true))
        assertNotNull(LiveAiAdvice.leaks("Vamos, arrancamos suave. Wait, I must not add content beyond the point."))
        assertNotNull(LiveAiAdvice.language("3 kilómetros y 20 minutos, goal cumplido.", spanish = true))
        assertNotNull(LiveAiAdvice.language("Kilometre 3 en 7 minutos 21, cada uno más rápido que el anterior.", spanish = true))
        assertNull(LiveAiAdvice.language("Kilómetro 3 en 7 minutos 21, 400 metros más y listo.", spanish = true))
        assertNull(LiveAiAdvice.language("Kilometre 3 in 7 minutes 21, goal in sight.", spanish = false))
        assertEquals(
            "Hombros sueltos y a disfrutar.",
            LiveAiAdvice
                .compose(
                    provider("Dime cómo vas.", "Hombros sueltos y a disfrutar."),
                    "k".repeat(20),
                    "claude-haiku-5-5",
                    "Spanish",
                    data(),
                    LiveCall(LiveTrigger.CADENCE, null, LiveFocus.TECHNIQUE, 2),
                )?.text,
        )
        assertNull(LiveAiAdvice.compose(provider("Dime cómo vas.", "Cuéntame qué tal."), "k".repeat(20), "claude-haiku-5-5", "Spanish", data(), LiveCall(LiveTrigger.CADENCE, null, LiveFocus.TECHNIQUE, 2)))
    }

    @Test fun `a milestone keeps a draft whose only flaw is an echo, rather than miss its few seconds`() {
        val bodies = mutableListOf<JSONObject>()
        val rejected = mutableListOf<String>()
        val line =
            LiveAiAdvice.compose(
                provider("¡Tercer kilómetro en 7 minutos 22, qué bien!", "unused") { bodies += it },
                "fake-key",
                "claude-haiku-5-5",
                "Spanish",
                data("AI" to "Tercer día de la semana en marcha."),
                kilometre,
                milestone = third,
            ) { _, problem -> rejected += problem }!!
        assertEquals("¡Tercer kilómetro en 7 minutos 22, qué bien!", line.text)
        assertEquals(1, bodies.size)
        assertTrue(rejected.single().contains("opens with"))
        assertEquals(
            "Hombros sueltos y a disfrutar del parque.",
            LiveAiAdvice
                .compose(
                    provider("Vas muy bien, de verdad.", "Hombros sueltos y a disfrutar del parque."),
                    "fake-key",
                    "claude-haiku-5-5",
                    "Spanish",
                    data("AI" to "Vas tranquilo y con buen ritmo."),
                    LiveCall(LiveTrigger.CADENCE, null, LiveFocus.TECHNIQUE, 2),
                )?.text,
        )
    }

    @Test fun `an echo of an earlier line is asked for again once, then allowed`() {
        val earlier = listOf("Vas tranquilo y con buen ritmo.", "¡Ese kilómetro te ha salido redondo, casi sin enterarte!")
        assertNotNull(LiveAiAdvice.repeats("Vas genial, sigue.", earlier))
        assertNotNull(LiveAiAdvice.repeats("Otro que te ha salido redondo, qué bien.", earlier))
        assertNull(LiveAiAdvice.repeats("Hombros sueltos y manos blandas.", earlier))
        assertNull(LiveAiAdvice.repeats("7 minutos 41 por kilómetro, clavado.", listOf("7 minutos 41 por kilómetro llevas de media.")))
        val call = LiveCall(LiveTrigger.CADENCE, null, LiveFocus.TECHNIQUE, 2)
        assertEquals(
            "Hombros sueltos y a disfrutar del parque.",
            LiveAiAdvice
                .compose(
                    provider("Vas muy bien, de verdad.", "Hombros sueltos y a disfrutar del parque."),
                    "fake-key",
                    "claude-haiku-5-5",
                    "Spanish",
                    data("AI" to earlier[0]),
                    call,
                )?.text,
        )
        assertEquals(
            "Vas con los hombros sueltos.",
            LiveAiAdvice
                .compose(
                    provider("Vas muy bien, de verdad.", "Vas con los hombros sueltos."),
                    "fake-key",
                    "claude-haiku-5-5",
                    "Spanish",
                    data("AI" to earlier[0]),
                    call,
                )?.text,
        )
        val avoid = LiveAiAdvice.avoid(data("AI" to "Vas tranquilo, sin prisa.", "AI" to "Qué tranquila va la mañana.", "LOCAL" to "1 kilómetro completado.").getJSONObject("coaching_context").getJSONArray("recent_spoken_feedback"))
        assertTrue(avoid.getJSONArray("openings_already_used").toString().contains("vas tranquilo"))
        assertTrue(avoid.getBoolean("effort_level_mentioned_recently"))
        assertEquals("""["tranquilo"]""", avoid.getJSONArray("words_already_overused").toString())
    }

    @Test fun `the sentence shape follows what is being said`() {
        val call = LiveCall(LiveTrigger.CADENCE, null, LiveFocus.MORALE, 0)
        assertEquals(LiveStyle.CELEBRATE, LiveAiAdvice.style(LivePoint("moment/goal", ""), call))
        assertTrue(LiveAiAdvice.style(LivePoint("slower/pace:1", ""), call) in setOf(LiveStyle.WARM, LiveStyle.CALM, LiveStyle.CUE_FIRST))
        assertEquals(3, (0..5).map { LiveAiAdvice.style(LivePoint("faster/surge", ""), call.copy(number = it)) }.toSet().size)
    }

    @Test fun `written paces and units become spoken ones, and markup never reaches the voice`() {
        assertEquals("Vas a 7 minutos 5 por kilómetro, genial.", LiveAiAdvice.clean("Vas a 7:05/km, **genial**.", spanish = true))
        assertEquals("That one took 7 minutes 41, and 2.2 kilometres are done.", LiveAiAdvice.clean("That one took 7:41, and 2.2 km are done."))
        assertEquals("Ritmo de 6 minutos 30 por kilómetro.", LiveAiAdvice.clean("Ritmo de 6:30 por kilómetro.", spanish = true))
        assertNull(LiveAiAdvice.clean("NONE"))
        assertNull(LiveAiAdvice.clean("NONE. No pace yet."))
        assertNull(LiveAiAdvice.clean("word ".repeat(LiveAiAdvice.MAX_WORDS + 1)))
        assertNull(LiveAiAdvice.clean("See http://example.com now"))
        assertEquals("Qué bien vas hoy.", LiveAiAdvice.clean("Qué bien vas hoy. " + "palabra ".repeat(LiveAiAdvice.MAX_WORDS).trim() + ".", spanish = true))
        assertTrue(LiveAiAdvice.mentionsTerrain("Suelta las piernas en la bajada."))
        assertFalse(LiveAiAdvice.mentionsTerrain("Hombros relajados y respira."))
    }

    @Test fun `a check-in that reuses a phrase from an earlier run is written again, and the earlier lines travel with it`() {
        val bodies = mutableListOf<JSONObject>()
        val heard =
            listOf(
                "Cada kilómetro de hoy te acerca a esa media maratón de abril.",
                "Ya llevas el 39 por ciento hecho, y ese ritmo te queda redondo.",
            )
        val line =
            LiveAiAdvice.compose(
                provider(
                    "Cada kilómetro de hoy cuenta, y lo estás sumando.",
                    "Otro bloque sólido en el bolsillo, sigue con esa soltura.",
                ) { bodies += it },
                "fake-key",
                "claude-haiku-5-5",
                "Spanish",
                data().put(EarlierRunLines.DATA_KEY, JSONArray(heard)),
                LiveCall(LiveTrigger.CADENCE, null, LiveFocus.MORALE, 4),
            )!!
        assertEquals("Otro bloque sólido en el bolsillo, sigue con esa soltura.", line.text)
        val first = JSONObject(bodies[0].getJSONArray("messages").getJSONObject(0).getString("content"))
        assertEquals(heard, first.getJSONArray(EarlierRunLines.PROMPT_KEY).let { a -> (0 until a.length()).map(a::getString) })
        val second = JSONObject(bodies[1].getJSONArray("messages").getJSONObject(0).getString("content"))
        assertTrue(second.getJSONObject("rejected_draft").getString("problem").contains("earlier run"))
        assertTrue(bodies[0].getString("system").contains("heard_on_earlier_runs"))
        assertNull(LiveAiAdvice.echoesEarlierRuns("Llevas 39 por ciento, sigue así.", heard))
    }

    @Test fun `a milestone that echoes an earlier run is still voiced at once`() {
        val line =
            LiveAiAdvice.compose(
                provider("¡Tercer kilómetro en 7 minutos 22, y cada kilómetro de hoy suma!"),
                "fake-key",
                "claude-haiku-5-5",
                "Spanish",
                data().put(EarlierRunLines.DATA_KEY, JSONArray(listOf("Cada kilómetro de hoy te acerca a la meta."))),
                kilometre,
                milestone = third,
            )
        assertEquals("¡Tercer kilómetro en 7 minutos 22, y cada kilómetro de hoy suma!", line?.text)
    }

    @Test fun `being pinned to a pace is said of the pace, never with the runner's gender`() {
        assertNotNull(LiveAiAdvice.gendered("Clavada en 6 minutos 12 por kilómetro, igual que antes."))
        assertNotNull(LiveAiAdvice.gendered("Estás clavado en tu media de toda la salida."))
        assertNotNull(LiveAiAdvice.gendered("¡Muy bien! Clavado, sigue así."))
        assertNotNull(LiveAiAdvice.gendered("Hoy vas clavada a tu ritmo de siempre."))
        assertNull(LiveAiAdvice.gendered("Ritmo clavado en 6 minutos 12 por kilómetro."))
        assertNull(LiveAiAdvice.gendered("Llevas el ritmo clavado, igual que antes."))
        assertNull(LiveAiAdvice.gendered("La media sigue clavada en 6 minutos 19."))
        assertNull(LiveAiAdvice.gendered("Tu ritmo sigue clavado, igual que antes."))
        assertNotNull(LiveAiAdvice.gendered("Sigue clavada así hasta el final."))
    }

    @Test fun `a kilometre or lap is only ever called by the number the phone gives`() {
        val numbers = mapOf("time_of_this_kilometre" to "5 minutes 1", "kilometre_number" to "4")
        val fourth = LivePoint("moment/km:4", "Kilometre 4 is done.", numbers)
        assertNotNull(LiveOrdinals.problem("Kilometre 5 is in the bag, 5 minutes 1!", fourth))
        assertNotNull(LiveOrdinals.problem("¡Quinto kilómetro en 5 minutos 1!", fourth))
        assertNotNull(LiveOrdinals.problem("Kilómetro cinco hecho.", fourth))
        assertNull(LiveOrdinals.problem("Kilometre 4 done in 5 minutes 1.", fourth))
        assertNull(LiveOrdinals.problem("¡Cuarto kilómetro en 5 minutos 1, a 5 minutos por kilómetro!", fourth))
        assertNull(LiveOrdinals.problem("Ya llevas 5 kilómetros y un segundo por kilómetro más rápido.", fourth))
        val second = LivePoint("moment/lap:2", "Lap 2 of the same circuit is done.")
        assertNotNull(LiveOrdinals.problem("Lap one is done.", second))
        assertNull(LiveOrdinals.problem("Second lap done, same rhythm.", second))
        val pace = LivePoint("pace/now:3", "Right now they are running faster than their average for this run.")
        assertNotNull(LiveOrdinals.problem("Kilómetro 7 ya, y vas más rápido.", pace))
        assertNull(LiveOrdinals.problem("Vas a 6 minutos por kilómetro, más rápido que tu media.", pace))
    }

    @Test fun `claims about the runner's body or effort are sent back, instructions are not`() {
        assertNotNull(LiveAiAdvice.body("Ese compás lo sostienes sin esfuerzo."))
        assertNotNull(LiveAiAdvice.body("Your legs are doing exactly what you asked of them!"))
        assertNotNull(LiveAiAdvice.body("Tu cuerpo te está pidiendo calma."))
        assertNull(LiveAiAdvice.body("Relax your shoulders and let your legs turn over quickly."))
        assertNull(LiveAiAdvice.body("Suelta los hombros y deja que tu cuerpo se relaje."))
    }

    @Test fun `a kilometre milestone carries its number and a draft with the wrong one is written again`() {
        val bodies = mutableListOf<JSONObject>()
        val line =
            LiveAiAdvice.compose(
                provider("¡Kilómetro 4 en 7 minutos 22!", "¡Tercer kilómetro en 7 minutos 22, y cada uno más rápido!") { bodies += it },
                "fake-key",
                "claude-haiku-5-5",
                "Spanish",
                data(),
                kilometre,
                milestone = third,
            )
        assertEquals("¡Tercer kilómetro en 7 minutos 22, y cada uno más rápido!", line?.text)
        val input =
            JSONObject(
                bodies
                    .first()
                    .getJSONArray("messages")
                    .getJSONObject(0)
                    .getString("content"),
            )
        assertEquals("3", input.getJSONObject("numbers").getString("kilometre_number"))
        assertTrue(
            JSONObject(
                bodies
                    .last()
                    .getJSONArray("messages")
                    .getJSONObject(0)
                    .getString("content"),
            ).has("rejected_draft"),
        )
    }

    @Test fun `welcoming the runner back is said without a gender`() {
        assertNotNull(LiveAiAdvice.gendered("Bienvenido de nuevo, ya estás otra vez en marcha."))
        assertNotNull(LiveAiAdvice.gendered("¡Bienvenida otra vez a la carrera!"))
        assertNull(LiveAiAdvice.gendered("De nuevo en marcha, busca tu paso poco a poco."))
        assertNull(LiveAiAdvice.gendered("Welcome back, easy does it."))
    }
}
