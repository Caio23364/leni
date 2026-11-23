import 'dotenv/config';
import express, { Request, Response } from 'express';
import cors from 'cors';
import { PrismaClient } from '@prisma/client';
import path from 'path';
import fs from 'fs';
import { calculateMetrics, checkLagTime, generatePredictionCloud, calculateActiveInsulin, calculateAdvancedMetrics } from './services/analytics';
import { PatternEngine } from './services/patterns';
import { syncLibreData } from './services/sync';
import { getAiResponse } from './services/ai';
import multer from 'multer';

const app = express();
const prisma = new PrismaClient();
const patternEngine = new PatternEngine();

app.use(cors());
app.use(express.json());
app.use(express.urlencoded({ extended: true }));

const upload = multer({ dest: 'temp/' });

// Ensure static folder exists
const staticPath = path.join(__dirname, '../static');
if (!fs.existsSync(staticPath)) {
  fs.mkdirSync(staticPath, { recursive: true });
}
app.use('/static', express.static(staticPath));

app.get('/api/dashboard', async (req: Request, res: Response) => {
  const lastReading = await prisma.glucoseReading.findFirst({ orderBy: { timestamp: 'desc' } });
  
  let readings: any[] = [];
  let recentForLag: any[] = [];

  if (lastReading) {
    const startDate = new Date(lastReading.timestamp.getTime() - 14 * 24 * 60 * 60 * 1000); // 14 days
    readings = await prisma.glucoseReading.findMany({
      where: { timestamp: { gte: startDate }, is_error: false },
      orderBy: { timestamp: 'asc' }
    });

    recentForLag = await prisma.glucoseReading.findMany({
      orderBy: { timestamp: 'desc' },
      take: 2
    });
    recentForLag.reverse();
  }

  const values = readings.map(r => r.value);
  const metrics = calculateMetrics(values);

  const lagTimeStatus = checkLagTime(
    recentForLag.map(r => r.value),
    recentForLag.map(r => r.timestamp)
  );

  let profile = await prisma.metabolicProfile.findFirst();
  if (!profile) {
    profile = await prisma.metabolicProfile.create({ data: {} });
  }

  // Calculate active insulin from last 4 hours
  const fourHoursAgo = new Date(Date.now() - 4 * 60 * 60 * 1000);
  const recentInsulins = await prisma.insulinEvent.findMany({
    where: { timestamp: { gte: fourHoursAgo } },
    orderBy: { timestamp: 'asc' }
  });
  
  // Transform type to match what calculateActiveInsulin expects
  const insulinData = recentInsulins.map(i => ({
    timestamp: i.timestamp,
    units: i.units || 0,
    type: i.type
  }));
  const activeInsulin = calculateActiveInsulin(insulinData);

  // Advanced Metrics
  const today = new Date();
  today.setHours(2, 0, 0, 0); // "Desde as 2 da manhã"
  const todayMeals = await prisma.mealEvent.findMany({
    where: { timestamp: { gte: today } }
  });
  const todayInsulins = await prisma.insulinEvent.findMany({
    where: { timestamp: { gte: today } }
  });
  const advancedMetrics = calculateAdvancedMetrics(readings, todayMeals, todayInsulins);

  res.json({
    metrics,
    advanced_metrics: advancedMetrics,
    lag_time: lagTimeStatus,
    active_insulin: activeInsulin,
    profile: {
      target_min: profile.target_min,
      target_max: profile.target_max,
      age: (profile as any).age,
      weight: (profile as any).weight
    }
  });
});

app.get('/api/chart-data', async (req: Request, res: Response) => {
  const lastReading = await prisma.glucoseReading.findFirst({ orderBy: { timestamp: 'desc' } });
  
  let history: any[] = [];
  let prediction: any[] = [];

  if (lastReading) {
    const startDate = new Date(lastReading.timestamp.getTime() - 24 * 60 * 60 * 1000);
    const readings = await prisma.glucoseReading.findMany({
      where: { timestamp: { gte: startDate } },
      orderBy: { timestamp: 'asc' }
    });

    history = readings.map(r => ({
      id: r.id,
      timestamp: r.timestamp.toISOString(),
      value: r.value,
      trend_arrow: r.trend_arrow,
      is_error: r.is_error
    }));

    // Calculate CV from last 12 valid readings (last ~2 hours)
    const validReadings = readings.filter(r => !r.is_error);
    const recentValues = validReadings.slice(-12).map(r => r.value);
    const metrics = calculateMetrics(recentValues);
    prediction = generatePredictionCloud(lastReading.timestamp, lastReading.value, metrics.cv);
  }

  const insulins = await prisma.insulinEvent.findMany({
    where: { timestamp: { gte: new Date(Date.now() - 24 * 60 * 60 * 1000) } }
  });
  
  const meals = await prisma.mealEvent.findMany({
    where: { timestamp: { gte: new Date(Date.now() - 24 * 60 * 60 * 1000) } }
  });

  res.json({ history, prediction, insulins, meals });
});

app.get('/api/insights', async (req: Request, res: Response) => {
  const startDate = new Date(Date.now() - 24 * 60 * 60 * 1000);

  const glucose = await prisma.glucoseReading.findMany({
    where: { timestamp: { gte: startDate }, is_error: false },
    orderBy: { timestamp: 'asc' }
  });
  const meals = await prisma.mealEvent.findMany({
    where: { timestamp: { gte: startDate } },
    orderBy: { timestamp: 'asc' }
  });
  const insulins = await prisma.insulinEvent.findMany({
    where: { timestamp: { gte: startDate } },
    orderBy: { timestamp: 'asc' }
  });

  let insights = patternEngine.getAllInsights(glucose, meals, insulins);

  if (insights.length === 0) {
    insights = [{
      id: 1,
      type: 'question',
      text: 'Tudo parece tranquilo nas últimas horas! Alguma nota extra?',
      options: ['🍽️ Comida', '💉 Insulina', '🧠 Estresse', '🤒 Doente', '🤷 Não sei']
    }];
  }

  res.json({ insights });
});

app.get('/api/timeline', async (req: Request, res: Response) => {
  const events: any[] = [];

  const meals = await prisma.mealEvent.findMany({ orderBy: { timestamp: 'desc' }, take: 10 });
  meals.forEach(m => {
    events.push({
      id: m.id,
      category: 'meal',
      timestamp: m.timestamp.toISOString(),
      type: 'Refeição',
      desc: `${m.carbs_g}g carbs - ${m.description || ''}`,
      source: m.source
    });
  });

  const insulins = await prisma.insulinEvent.findMany({ orderBy: { timestamp: 'desc' }, take: 10 });
  insulins.forEach(i => {
    events.push({
      id: i.id,
      category: 'insulin',
      timestamp: i.timestamp.toISOString(),
      type: `Insulina ${i.type}`,
      desc: `${i.units}U`,
      source: i.source
    });
  });

  const contexts = await prisma.contextEvent.findMany({ orderBy: { timestamp: 'desc' }, take: 10 });
  contexts.forEach(c => {
    events.push({
      id: c.id,
      category: 'context',
      timestamp: c.timestamp.toISOString(),
      type: c.event_type,
      desc: c.description || '',
      source: 'Manual'
    });
  });

  events.sort((a, b) => new Date(b.timestamp).getTime() - new Date(a.timestamp).getTime());
  res.json({ events: events.slice(0, 20) });
});

app.post('/api/events', async (req: Request, res: Response) => {
  const { insight_id, answer, description } = req.body;
  console.log(`Evento recebido: ${answer} - ${description}`);

  const newEvent = await prisma.contextEvent.create({
    data: {
      insight_id: Number(insight_id) || 0,
      event_type: answer,
      description: description || null
    }
  });

  res.json({ status: 'success', recorded: newEvent });
});

app.delete('/api/events/:category/:id', async (req: Request, res: Response) => {
  const { category, id } = req.params;
  const numId = Number(id);

  try {
    if (category === 'meal') {
      await prisma.mealEvent.delete({ where: { id: numId } });
    } else if (category === 'insulin') {
      await prisma.insulinEvent.delete({ where: { id: numId } });
    } else if (category === 'context') {
      await prisma.contextEvent.delete({ where: { id: numId } });
    } else {
      return res.status(400).json({ error: 'Categoria inválida' });
    }
    res.json({ status: 'success' });
  } catch (error: any) {
    res.status(500).json({ status: 'error', message: error.message });
  }
});

app.post('/api/calibrate', async (req: Request, res: Response) => {
  const { value } = req.body;
  if (!value || isNaN(value)) {
    return res.status(400).json({ error: 'Valor inválido' });
  }
  const newValue = await prisma.glucoseReading.create({
    data: {
      timestamp: new Date(),
      value: Number(value),
      trend_arrow: '→',
      is_scan: true
    }
  });
  res.json({ status: 'success', recorded: newValue });
});

app.post('/api/manual/meal', async (req: Request, res: Response) => {
  const { carbs, description } = req.body;
  const newMeal = await prisma.mealEvent.create({
    data: {
      timestamp: new Date(),
      carbs_g: carbs ? Number(carbs) : null,
      description: description || null,
      source: 'Manual'
    }
  });
  res.json({ status: 'success', recorded: newMeal });
});

app.post('/api/manual/insulin', async (req: Request, res: Response) => {
  const { units, type } = req.body;
  const newInsulin = await prisma.insulinEvent.create({
    data: {
      timestamp: new Date(),
      units: units ? Number(units) : null,
      type: type || 'Rápida',
      source: 'Manual'
    }
  });
  res.json({ status: 'success', recorded: newInsulin });
});

app.patch('/api/readings/:id/error', async (req: Request, res: Response) => {
  const { id } = req.params;
  const { is_error } = req.body;
  
  try {
    const updated = await prisma.glucoseReading.update({
      where: { id: Number(id) },
      data: { is_error: Boolean(is_error) }
    });
    res.json({ status: 'success', updated });
  } catch(e: any) {
    res.status(500).json({ status: 'error', message: e.message });
  }
});

app.post('/api/sync', async (req: Request, res: Response) => {
  try {
    const result = await syncLibreData();
    res.json({ status: 'success', data: result });
  } catch (error: any) {
    res.status(500).json({ status: 'error', message: error.message || error });
  }
});

import { HealthConnectAdapter } from './services/providers/HealthConnectAdapter';
const healthConnectAdapter = new HealthConnectAdapter();

app.post('/api/sync/health-connect', async (req: Request, res: Response) => {
  try {
    const rawData = req.body.readings;
    if (!rawData || !Array.isArray(rawData)) {
      return res.status(400).json({ status: 'error', message: 'Invalid payload. Expected "readings" array.' });
    }

    const parsedData = healthConnectAdapter.parseData(rawData);
    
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
    
    // Pattern Engine could be triggered here to check for anomalies with new data

    res.json({ status: 'success', inserted: newReadingsCount });
  } catch (error: any) {
    res.status(500).json({ status: 'error', message: error.message || error });
  }
});

app.get('/api/profile', async (req: Request, res: Response) => {
  let profile = await prisma.metabolicProfile.findFirst() as any;
  if (!profile) {
    profile = await prisma.metabolicProfile.create({ data: {} }) as any;
  }
  res.json({
    age: profile.age,
    weight: profile.weight
  });
});

app.post('/api/profile', async (req: Request, res: Response) => {
  const { age, weight } = req.body;
  let profile = await prisma.metabolicProfile.findFirst() as any;
  if (!profile) {
    profile = await prisma.metabolicProfile.create({ data: {} }) as any;
  }
  
  const updated = await prisma.metabolicProfile.update({
    where: { id: profile.id },
    data: { 
      age: age ? Number(age) : null,
      weight: weight ? Number(weight) : null
    } as any
  });
  
  res.json({ status: 'success', profile: updated });
});

const chatRequestTimestamps: number[] = [];

app.post('/api/chat', upload.single('file'), async (req: Request, res: Response) => {
  try {
    const now = Date.now();
    // Remove timestamps older than 60 seconds
    while (chatRequestTimestamps.length > 0 && chatRequestTimestamps[0] < now - 60000) {
      chatRequestTimestamps.shift();
    }
    
    if (chatRequestTimestamps.length >= 5) {
      if (req.file && fs.existsSync(req.file.path)) {
        fs.unlinkSync(req.file.path);
      }
      return res.json({ 
        response: "⚠️ **Limite de proteção ativado**: Você atingiu o limite seguro de 5 requisições por minuto configurado para proteger sua cota gratuita da API do Gemini. Aguarde alguns segundos.", 
        audio: null 
      });
    }
    chatRequestTimestamps.push(now);
    const historyStr = req.body.history || '[]';
    let history = [];
    try {
      history = JSON.parse(historyStr);
    } catch (e) {}
    
    const file = req.file;
    console.log("Recebendo request no /api/chat", { file: file?.originalname });

    const response = await getAiResponse(history, file);

    if (file && fs.existsSync(file.path)) {
      fs.unlinkSync(file.path);
    }

    res.json({ response: response.text, audio: response.audioBase64 });
  } catch (err: any) {
    console.error("Erro crítico na rota /api/chat:", err);
    res.status(500).json({ error: err.message });
  }
});

app.get('/api/settings', (req: Request, res: Response) => {
  const envPath = path.join(process.cwd(), '.env');
  let settings: any = {
    GEMINI_API_KEY: '',
    GEMINI_MODEL: 'gemini-3.6-flash',
    LIBRE_EMAIL: '',
    LIBRE_PASSWORD: '',
    LIBRE_REGION: '',
    NOTIFICATIONS_ENABLED: 'true'
  };

  if (fs.existsSync(envPath)) {
    const envContent = fs.readFileSync(envPath, 'utf-8');
    const lines = envContent.split('\n');
    lines.forEach(line => {
      const [key, ...val] = line.split('=');
      if (key && val.length > 0) {
        settings[key.trim()] = val.join('=').trim().replace(/^"|'|$/g, '').replace(/"|'$/g, '');
      }
    });
  }

  res.json(settings);
});

app.post('/api/settings', (req: Request, res: Response) => {
  const { GEMINI_API_KEY, GEMINI_MODEL, LIBRE_EMAIL, LIBRE_PASSWORD, LIBRE_REGION, NOTIFICATIONS_ENABLED } = req.body;
  const envPath = path.join(process.cwd(), '.env');
  
  let envDict: any = {};
  if (fs.existsSync(envPath)) {
    const envContent = fs.readFileSync(envPath, 'utf-8');
    const lines = envContent.split('\n');
    lines.forEach(line => {
      const [key, ...val] = line.split('=');
      if (key && key.trim() !== '') {
        envDict[key.trim()] = val.join('=').trim();
      }
    });
  }

  if (GEMINI_API_KEY !== undefined) envDict['GEMINI_API_KEY'] = GEMINI_API_KEY;
  if (GEMINI_MODEL !== undefined) envDict['GEMINI_MODEL'] = GEMINI_MODEL;
  if (LIBRE_EMAIL !== undefined) envDict['LIBRE_EMAIL'] = LIBRE_EMAIL;
  if (LIBRE_PASSWORD !== undefined) envDict['LIBRE_PASSWORD'] = LIBRE_PASSWORD;
  if (LIBRE_REGION !== undefined) envDict['LIBRE_REGION'] = LIBRE_REGION;
  if (NOTIFICATIONS_ENABLED !== undefined) envDict['NOTIFICATIONS_ENABLED'] = NOTIFICATIONS_ENABLED;

  const newEnvContent = Object.keys(envDict).map(k => `${k}=${envDict[k]}`).join('\n');
  fs.writeFileSync(envPath, newEnvContent, 'utf-8');

  // Update memory
  Object.keys(envDict).forEach(k => {
    process.env[k] = envDict[k];
  });

  res.json({ status: 'success' });
});

app.get('/', (req, res) => {
  const indexPath = path.join(staticPath, 'index.html');
  if (fs.existsSync(indexPath)) {
    res.sendFile(indexPath);
  } else {
    res.send("Static index.html not found. Servidor API rodando!");
  }
});

const PORT = process.env.PORT || 8000;
app.listen(PORT, () => {
  console.log(`🚀 Metabolic Intelligence API (Node.js) is running on port ${PORT}`);
});
