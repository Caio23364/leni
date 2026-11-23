import { ICGMProvider, GlucoseDataPoint } from "./CGMProvider";

export class HealthConnectAdapter implements ICGMProvider {
  /**
   * Health Connect is push-based (from Android). 
   * Our backend cannot fetch directly from it.
   */
  async fetchData(): Promise<GlucoseDataPoint[] | null> {
    return null;
  }

  parseData(rawData: any[]): GlucoseDataPoint[] {
    const readings: GlucoseDataPoint[] = [];
    if (!Array.isArray(rawData)) return readings;

    for (const record of rawData) {
      if (!record || !record.time || !record.level) continue;
      
      // HealthConnect stores glucose in mg/dL or mmol/L. Assuming the client sends mg/dL mapped to "level".
      readings.push({
        timestamp: new Date(record.time),
        value: Number(record.level),
        trend_arrow: record.trend_arrow ? String(record.trend_arrow) : null,
        source: "Health Connect"
      });
    }
    return readings;
  }
}
