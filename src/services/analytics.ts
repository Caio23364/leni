export function calculateMetrics(glucoseValues: number[]) {
  const validValues = glucoseValues.filter((v) => v !== null && v !== undefined && !isNaN(v));

  if (validValues.length === 0) {
    return {
      tir: 0.0,
      hypo: 0.0,
      severe_hypo: 0.0,
      hyper: 0.0,
      severe_hyper: 0.0,
      cv: 0.0,
      mean: 0.0,
      gmi: 0.0,
      total_readings: 0,
    };
  }

  const totalReadings = validValues.length;

  const inTarget = validValues.filter((v) => v >= 70 && v <= 180).length;
  const inHypo = validValues.filter((v) => v < 70).length;
  const inSevereHypo = validValues.filter((v) => v < 54).length;
  const inHyper = validValues.filter((v) => v > 180).length;
  const inSevereHyper = validValues.filter((v) => v > 250).length;

  const tir = (inTarget / totalReadings) * 100;
  const hypo = (inHypo / totalReadings) * 100;
  const severe_hypo = (inSevereHypo / totalReadings) * 100;
  const hyper = (inHyper / totalReadings) * 100;
  const severe_hyper = (inSevereHyper / totalReadings) * 100;

  const sum = validValues.reduce((a, b) => a + b, 0);
  const mean = sum / totalReadings;

  let stdGlucose = 0;
  if (totalReadings > 1) {
    const variance =
      validValues.reduce((acc, v) => acc + Math.pow(v - mean, 2), 0) / (totalReadings - 1); // ddof=1
    stdGlucose = Math.sqrt(variance);
  }

  let cv = 0;
  if (stdGlucose > 0 && mean > 0) {
    cv = (stdGlucose / mean) * 100;
  }

  // GMI (%) = 3.31 + (0.02392 * Mean_Glucose_mg/dL)
  const gmi = 3.31 + 0.02392 * mean;

  return {
    tir: Number(tir.toFixed(1)),
    hypo: Number(hypo.toFixed(1)),
    severe_hypo: Number(severe_hypo.toFixed(1)),
    hyper: Number(hyper.toFixed(1)),
    severe_hyper: Number(severe_hyper.toFixed(1)),
    cv: Number(cv.toFixed(1)),
    mean: Number(mean.toFixed(1)),
    gmi: Number(gmi.toFixed(1)),
    total_readings: totalReadings,
  };
}

export function calculateAdvancedMetrics(
  readings: { timestamp: Date; value: number }[],
  meals: { carbs_g: number | null }[],
  insulins: { units: number | null }[]
) {
  if (readings.length === 0) {
    return {
      tir_streak_formatted: "0m",
      days_tir_70_streak: 0,
      exact_100_count: 0,
      highs_24h: 0,
      lows_24h: 0,
      total_carbs: 0,
      total_insulin: 0,
    };
  }

  // 1. TIR Streak (Current continuous time in range 70-180)
  let tirStreakMs = 0;
  const sortedReadings = [...readings].sort((a, b) => b.timestamp.getTime() - a.timestamp.getTime()); // Newest first
  let oldestInStreak = sortedReadings[0].timestamp;
  let inStreak = true;

  for (const r of sortedReadings) {
    if (r.value >= 70 && r.value <= 180) {
      if (inStreak) {
        oldestInStreak = r.timestamp;
      }
    } else {
      inStreak = false;
      break;
    }
  }

  if (sortedReadings[0].value >= 70 && sortedReadings[0].value <= 180) {
    tirStreakMs = sortedReadings[0].timestamp.getTime() - oldestInStreak.getTime();
  }
  
  let tir_streak_formatted = "0m";
  if (tirStreakMs > 0) {
    const hours = Math.floor(tirStreakMs / (1000 * 60 * 60));
    const mins = Math.floor((tirStreakMs % (1000 * 60 * 60)) / (1000 * 60));
    if (hours > 0) {
      tir_streak_formatted = `${hours}h ${mins}m`;
    } else {
      tir_streak_formatted = `${mins}m`;
    }
  }

  // 2. >70% TIR Streak (Consecutive days with TIR >= 70%)
  // Group readings by day string "YYYY-MM-DD"
  const dailyReadings: Record<string, number[]> = {};
  for (const r of readings) {
    const dayStr = r.timestamp.toISOString().split("T")[0];
    if (!dailyReadings[dayStr]) {
      dailyReadings[dayStr] = [];
    }
    dailyReadings[dayStr].push(r.value);
  }

  const days = Object.keys(dailyReadings).sort((a, b) => (a < b ? 1 : -1)); // Newest first
  let days_tir_70_streak = 0;
  for (const day of days) {
    const vals = dailyReadings[day];
    const inRange = vals.filter((v) => v >= 70 && v <= 180).length;
    const tir = (inRange / vals.length) * 100;
    if (tir >= 70) {
      days_tir_70_streak++;
    } else {
      break; // Streak broken
    }
  }

  // 3. Exact 100 count (Last 7 days - assuming `readings` has 14 days, we filter)
  const sevenDaysAgo = new Date(Date.now() - 7 * 24 * 60 * 60 * 1000);
  const exact_100_count = readings.filter(r => r.timestamp >= sevenDaysAgo && r.value === 100).length;

  // 4. Highs and Lows in last 24h
  const twentyFourHoursAgo = new Date(Date.now() - 24 * 60 * 60 * 1000);
  let highs_24h = 0;
  let lows_24h = 0;
  for (const r of readings) {
    if (r.timestamp >= twentyFourHoursAgo) {
      if (r.value > 180) highs_24h++;
      if (r.value < 70) lows_24h++;
    }
  }

  // 5. Total Carbs and Bolus (From arguments, already filtered for today)
  const total_carbs = meals.reduce((acc, m) => acc + (m.carbs_g || 0), 0);
  const total_insulin = insulins.reduce((acc, i) => acc + (i.units || 0), 0);

  return {
    tir_streak_formatted,
    days_tir_70_streak,
    exact_100_count,
    highs_24h,
    lows_24h,
    total_carbs,
    total_insulin,
  };
}

export function checkLagTime(recentGlucose: number[], recentTimes: Date[]) {
  if (recentGlucose.length < 2 || recentTimes.length < 2) {
    return { warning: false, roc: 0.0 };
  }

  const val1 = recentGlucose[recentGlucose.length - 2];
  const val2 = recentGlucose[recentGlucose.length - 1];

  const t1 = new Date(recentTimes[recentTimes.length - 2]).getTime();
  const t2 = new Date(recentTimes[recentTimes.length - 1]).getTime();

  const diffMins = (t2 - t1) / 1000 / 60;
  if (diffMins <= 0) {
    return { warning: false, roc: 0.0 };
  }

  const roc = (val2 - val1) / diffMins;
  return {
    warning: Math.abs(roc) >= 2.0,
    roc: Number(roc.toFixed(2)),
  };
}

export function generatePredictionCloud(lastTimestamp: Date, lastVal: number, cv: number) {
  const cloud = [];
  let currentT = new Date(lastTimestamp).getTime();
  const variance = Math.max(cv, 10.0) / 100.0;

  for (let i = 1; i <= 6; i++) {
    currentT += 10 * 60 * 1000; // 10 minutes
    const spread = lastVal * variance * (i / 6.0);

    cloud.push({
      timestamp: new Date(currentT).toISOString(),
      predicted: lastVal,
      min: Number((lastVal - spread).toFixed(1)),
      max: Number((lastVal + spread).toFixed(1)),
    });
  }

  return cloud;
}

export function calculateActiveInsulin(insulins: { timestamp: Date, units: number, type: string }[]) {
  let active = 0;
  let maxDurationLeft = 0;
  const now = Date.now();
  
  for (const ins of insulins) {
    if (!ins.units) continue;
    if (ins.type !== 'Rápida') continue;
    
    // Assume 4 hours duration for rapid insulin
    const durationMins = 240; 
    const elapsedMins = (now - new Date(ins.timestamp).getTime()) / 60000;
    
    if (elapsedMins < durationMins && elapsedMins >= 0) {
      const remaining = ins.units * (1 - elapsedMins / durationMins);
      active += remaining;
      maxDurationLeft = Math.max(maxDurationLeft, durationMins - elapsedMins);
    }
  }

  return {
    activeUnits: Number(active.toFixed(2)),
    durationLeft: Math.round(maxDurationLeft)
  };
}
