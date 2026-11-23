import { PrismaClient } from "@prisma/client";
import { LibreAdapter } from "./providers/LibreAdapter";

const prisma = new PrismaClient();
const libreAdapter = new LibreAdapter();

export async function syncLibreData() {
  const parsedData = await libreAdapter.fetchData();
  
  if (!parsedData || parsedData.length === 0) {
    return null;
  }

  let newReadingsCount = 0;

  for (const reading of parsedData) {
    const existing = await prisma.glucoseReading.findFirst({
      where: { timestamp: reading.timestamp }
    });
    
    if (!existing) {
      await prisma.glucoseReading.create({
        data: {
          timestamp: reading.timestamp,
          value: reading.value,
          trend_arrow: reading.trend_arrow,
          is_scan: false,
        }
      });
      newReadingsCount++;
    }
  }

  console.log(`Inserted ${newReadingsCount} new historical readings from LibreLinkUp.`);
  return parsedData[0];
}
