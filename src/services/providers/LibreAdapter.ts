import { LibreLinkClient } from "libre-link-unofficial-api";
import { ICGMProvider, GlucoseDataPoint } from "./CGMProvider";

export class LibreAdapter implements ICGMProvider {
  private rateLimitUntil: number | null = null;
  private lastSyncTime: number = 0;
  private readonly MIN_SYNC_INTERVAL = 60 * 1000;

  async fetchData(): Promise<GlucoseDataPoint[] | null> {
    const now = Date.now();
    
    if (this.rateLimitUntil && now < this.rateLimitUntil) {
      const remainingMinutes = Math.ceil((this.rateLimitUntil - now) / 60000);
      console.warn(`⚠️ Sincronização bloqueada: Respeitando rate limit (430). Retornando em ${remainingMinutes}m.`);
      return null;
    }

    if (now - this.lastSyncTime < this.MIN_SYNC_INTERVAL) {
      console.log("⚠️ Sincronização ignorada: Intervalo mínimo de 1 minuto não atingido.");
      return null;
    }

    const client = new LibreLinkClient({
      email: process.env.LIBRE_EMAIL || "",
      password: process.env.LIBRE_PASSWORD || "",
      lluVersion: "4.17.0",
    });

    try {
      console.log("Logging into LibreLinkUp...");
      await client.login();
      
      console.log("Fetching historical readings...");
      const history = await client.history();
      
      if (history && history.length > 0) {
        this.lastSyncTime = Date.now();
        return this.parseData(history);
      }
      this.lastSyncTime = Date.now();
      return null;
    } catch (error: any) {
      if (error?.message?.includes("430") || error?.message?.includes("429")) {
        this.rateLimitUntil = Date.now() + 15 * 60 * 1000;
        console.warn("⚠️ LibreLinkUp API Rate Limited (430). Tentando novamente mais tarde.");
        return null;
      }
      console.error("Error syncing libre data:", error);
      throw error;
    }
  }

  parseData(rawData: any[]): GlucoseDataPoint[] {
    const readings: GlucoseDataPoint[] = [];
    for (const reading of rawData) {
      if (!reading || !reading.value || !reading.timestamp) continue;
      readings.push({
        timestamp: new Date(reading.timestamp),
        value: reading.value,
        trend_arrow: reading.trend !== undefined && reading.trend !== null ? String(reading.trend) : null,
        source: "LibreLinkUp"
      });
    }
    return readings;
  }
}
