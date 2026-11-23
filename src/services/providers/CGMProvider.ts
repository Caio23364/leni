export interface GlucoseDataPoint {
  timestamp: Date;
  value: number;
  trend_arrow?: string | null;
  source: string;
}

export interface ICGMProvider {
  /**
   * Fetches data from the provider.
   * If it's a push-based provider (like Health Connect sending POST), this might not do anything.
   */
  fetchData(): Promise<GlucoseDataPoint[] | null>;
  
  /**
   * Parses raw incoming data from the provider into standardized data points.
   */
  parseData(rawData: any): GlucoseDataPoint[];
}
