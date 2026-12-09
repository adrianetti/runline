package com.runline.app.core

import org.json.JSONObject

data class SessionIntent(
    val goal: CoachConfig,
    val source: String,
    val suggestionId: String? = null,
    val routeId: String? = null,
    val kind: SmartRunKind? = null,
) {
    init {
        require(goal.isValid() && source in setOf("free", "manual", "smart"))
        require(suggestionId == null || suggestionId.length <= 100)
        require(routeId == null || ROUTE_ID.matches(routeId))
    }

    fun applyTo(preferences: CoachConfig) =
        preferences.copy(
            goal = goal.goal,
            distanceKm = goal.distanceKm,
            paceSecondsPerKm = goal.paceSecondsPerKm,
            targetMinutes = goal.targetMinutes,
            paceMinSecondsPerKm = goal.paceMinSecondsPerKm,
            paceMaxSecondsPerKm = goal.paceMaxSecondsPerKm,
            effortIntent = goal.effortIntent,
            intervals = goal.intervals,
        )

    fun json() =
        JSONObject()
            .put("version", 1)
            .put("source", source)
            .put("suggestion_id", suggestionId ?: JSONObject.NULL)
            .put("goal", goal.goal.name)
            .put("distance_km", goal.distanceKm)
            .put("pace_seconds", goal.paceSecondsPerKm)
            .put("minutes", goal.targetMinutes)
            .put("pace_min", goal.paceMinSecondsPerKm ?: JSONObject.NULL)
            .put("pace_max", goal.paceMaxSecondsPerKm ?: JSONObject.NULL)
            .put("effort", goal.effortIntent?.name ?: JSONObject.NULL)
            .put("route_id", routeId ?: JSONObject.NULL)
            .put(KIND, kind?.name ?: JSONObject.NULL)
            .put(INTERVALS, goal.intervals?.json() ?: JSONObject.NULL)

    companion object {
        val ROUTE_ID = Regex("[a-z0-9][a-z0-9-]{2,79}")
        private const val KIND = "kind"
        private const val INTERVALS = "intervals"

        fun free() = SessionIntent(CoachConfig(), "free")

        fun parse(text: String): SessionIntent {
            require(text.length <= 4000)
            val j = JSONObject(text)
            require(j.getInt("version") == 1)

            fun number(key: String) = if (j.isNull(key)) null else j.getInt(key)
            return SessionIntent(
                CoachConfig(
                    goal = CoachGoal.valueOf(j.getString("goal")),
                    distanceKm = j.getDouble("distance_km"),
                    paceSecondsPerKm = j.getInt("pace_seconds"),
                    targetMinutes = j.getDouble("minutes"),
                    paceMinSecondsPerKm = number("pace_min"),
                    paceMaxSecondsPerKm = number("pace_max"),
                    effortIntent = if (j.isNull("effort")) null else SmartRunEffort.valueOf(j.getString("effort")),
                    intervals = if (j.isNull(INTERVALS)) null else IntervalPlan.parse(j.getJSONObject(INTERVALS)),
                ),
                j.getString("source"),
                if (j.isNull("suggestion_id")) null else j.getString("suggestion_id"),
                if (!j.has("route_id") || j.isNull("route_id")) null else j.getString("route_id"),
                if (j.isNull(KIND)) null else SmartRunKind.valueOf(j.getString(KIND)),
            )
        }
    }
}
