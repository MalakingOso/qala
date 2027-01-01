package com.qala.app.workout

import com.qala.data.model.BarKind
import com.qala.data.model.PlateSettings
import com.qala.data.model.WeightUnit

/** What [bar] weighs empty: what Settings has for it in pounds, and in kilograms the usual 20, or 10 for an EZ bar. */
fun emptyBar(bar: BarKind, unit: WeightUnit, setup: PlateSettings = PlateSettings()): Double =
    if (unit == WeightUnit.Lb) setup.weightOf(bar) else if (bar == BarKind.Ez) 10.0 else 20.0

/** How far a weight stepper moves: the smallest pair of plates on each side, 5 lb or 2.5 kg. */
fun weightStep(unit: WeightUnit): Double = if (unit == WeightUnit.Kg) 2.5 else 5.0
