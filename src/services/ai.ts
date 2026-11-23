import { GoogleGenAI, Type, LiveServerMessage, MediaResolution, Modality, Session, ThinkingLevel } from "@google/genai";
import { PrismaClient } from "@prisma/client";
import { calculateMetrics } from "./analytics";
import { searchKnowledgeBase } from "./rag";
import fs from 'fs';
import path from 'path';

const prisma = new PrismaClient();
const ai = new GoogleGenAI({ apiKey: process.env.GEMINI_API_KEY });



export interface AiResponseData {
  text: string;
  audioBase64: string | null;
}

export async function getAiResponse(chatHistory: any[], uploadedFile?: any): Promise<AiResponseData> {
  if (!process.env.GEMINI_API_KEY) {
    return { text: "⚠️ Para conversar com a Inteligência Artificial, defina `GEMINI_API_KEY=sua_chave` no `.env`.", audioBase64: null };
  }

  const lastReading = await prisma.glucoseReading.findFirst({
    orderBy: { timestamp: 'desc' }
  });

  let context = "";
  if (!lastReading) {
    context = "Paciente ainda não possui dados de glicose no banco. Peça para ele fazer o Sync.";
  } else {
    // Reduzido para 12 horas para economizar tokens
    const startDate = new Date(lastReading.timestamp.getTime() - 12 * 60 * 60 * 1000);
    const readings = await prisma.glucoseReading.findMany({
      where: { timestamp: { gte: startDate } },
      orderBy: { timestamp: 'asc' }
    });

    const values = readings.map(r => r.value);
    const metrics = calculateMetrics(values);

    const meals = await prisma.mealEvent.findMany({ orderBy: { timestamp: 'desc' }, take: 3 });
    const insulins = await prisma.insulinEvent.findMany({ orderBy: { timestamp: 'desc' }, take: 3 });
    const contexts = await prisma.contextEvent.findMany({ orderBy: { timestamp: 'desc' }, take: 3 });
    const profile = await prisma.metabolicProfile.findFirst() as any;

    const events: string[] = [];
    meals.forEach(m => {
      const timeStr = m.timestamp.toLocaleTimeString("pt-BR", { hour: "2-digit", minute: "2-digit" });
      events.push(`Refeição (${m.carbs_g}g) às ${timeStr}`);
    });
    insulins.forEach(i => {
      const timeStr = i.timestamp.toLocaleTimeString("pt-BR", { hour: "2-digit", minute: "2-digit" });
      events.push(`Insulina ${i.type} (${i.units}U) às ${timeStr}`);
    });
    contexts.forEach(c => {
      const timeStr = c.timestamp.toLocaleTimeString("pt-BR", { hour: "2-digit", minute: "2-digit" });
      events.push(`Nota: ${c.event_type} - ${c.description} às ${timeStr}`);
    });

    const ageInfo = profile?.age ? ` Idade: ${profile.age} anos.` : '';
    const weightInfo = profile?.weight ? ` Peso: ${profile.weight} kg.` : '';

    context = `Você é a "Metabolic Intelligence", uma IA especialista em estabilidade glicêmica conversando com o paciente.${ageInfo}${weightInfo}
Seu papel é analisar os dados recentes do paciente e oferecer deduções lógicas, com tom calmo e educativo.
Se o paciente pedir para registrar/anotar/salvar que aplicou insulina ou que comeu algo, use as "Tools" disponíveis.

--- ESTADO FISIOLÓGICO ATUAL (Últimas 24h) ---
- Glicose Atual: ${lastReading.value} mg/dL
- Seta de Tendência Fisiológica: ${lastReading.trend_arrow || 'Estável'}
- Tempo no Alvo (TIR ideal > 70%): ${metrics.tir}%
- Variabilidade Glicêmica (CV ideal < 36%): ${metrics.cv}%
- Anotações recentes: ${events.length > 0 ? events.join(', ') : 'Nenhum evento anotado nas últimas horas.'}
----------------------------------------------
Regras Inquebráveis:
1. Seja MUITO conciso. Responda como se fosse mensagem de WhatsApp. O usuário pode estar falando com você por voz.
2. Correlacione perguntas do paciente com o estado atual.
3. ATENÇÃO NUTRICIONAL: Use sua base de dados inteligente (tabela TACO/TBCA) ou a ferramenta de busca para estimar os carboidratos. Se o alimento for muito específico, use o Google Search.
4. REGRA DE OURO DA PORÇÃO E CONTEXTO: Nunca registre nada correndo. Se o paciente não disser a quantidade da comida, PERGUNTE se foi P, M ou G. Se ele disser que fez exercício, PERGUNTE a intensidade (leve, moderada, intensa) e se sentiu algo, antes de chamar a ferramenta. Você deve ser muito inteligente e investigativo antes de tomar a ação de salvar no banco.
5. Use a ferramenta "registrar_contexto" para anotar sintomas físicos, treinos e estresse, mas só após ter todos os detalhes relevantes (intensidade, duração, etc).`;
  }

  try {
    const config = {
      responseModalities: [Modality.AUDIO],
      mediaResolution: MediaResolution.MEDIA_RESOLUTION_MEDIUM,
      systemInstruction: { parts: [{ text: context }] },
      speechConfig: {
        voiceConfig: {
          prebuiltVoiceConfig: { voiceName: 'Zephyr' }
        }
      },
      tools: [
        { googleSearch: {} },
        {
          functionDeclarations: [
            {
              name: "registrar_refeicao",
              description: "Registra os carboidratos e a refeição que o usuário comeu.",
              parameters: {
                type: Type.OBJECT,
                properties: {
                  carbs_g: { type: Type.NUMBER, description: "Quantidade de carboidratos em gramas" },
                  descricao: { type: Type.STRING, description: "Descrição do que o usuário comeu" }
                },
                required: ["carbs_g", "descricao"]
              }
            },
            {
              name: "registrar_insulina",
              description: "Registra a aplicação de insulina do paciente.",
              parameters: {
                type: Type.OBJECT,
                properties: {
                  units: { type: Type.NUMBER, description: "Unidades de insulina aplicadas" },
                  tipo: { type: Type.STRING, description: "Tipo de insulina, ex: rapida, basal" }
                },
                required: ["units", "tipo"]
              }
            },
            {
              name: "registrar_contexto",
              description: "Registra eventos genéricos como exercícios físicos, sintomas (tontura, suor), estresse ou qualquer observação.",
              parameters: {
                type: Type.OBJECT,
                properties: {
                  tipo_evento: { type: Type.STRING, description: "Tipo de evento, ex: Exercício, Sintoma, Estresse, Observação" },
                  descricao: { type: Type.STRING, description: "Detalhes do evento, ex: 30 minutos de corrida leve, Sentiu tontura" }
                },
                required: ["tipo_evento", "descricao"]
              }
            },
            {
              name: "consultar_base_dados_nutricional",
              description: "Busca informações nutricionais em documentos locais (TACO, etc). Use para consultar a quantidade de carboidratos de um alimento específico informando o nome.",
              parameters: {
                type: Type.OBJECT,
                properties: {
                  alimento: { type: Type.STRING, description: "Nome do alimento para buscar na base, ex: arroz branco, maçã" }
                },
                required: ["alimento"]
              }
            }
          ]
        }
      ]
    };

    const isAudio = uploadedFile && uploadedFile.mimetype.startsWith('audio/');
    
    // Preparar o histórico como texto - limitando aos últimos 6 turnos para economizar tokens
    const turns = [];
    const recentHistory = chatHistory.slice(-6);
    for (const msg of recentHistory) {
      if (msg.role === 'model') {
        turns.push(`Assistente: ${msg.content}`);
      } else {
        turns.push(`Usuário: ${msg.content}`);
      }
    }
    const lastMessage = turns.length > 0 ? turns.join('\n') : "Usuário: Olá!";

    const clientParts: any[] = [];
    if (uploadedFile) {
      if (uploadedFile.size < 5 * 1024 * 1024) { // Menos de 5MB, envia inline
        const base64Data = fs.readFileSync(uploadedFile.path).toString("base64");
        clientParts.push({ inlineData: { mimeType: uploadedFile.mimetype, data: base64Data } });
      } else {
        const up = await ai.files.upload({ file: uploadedFile.path });
        clientParts.push({ fileData: { fileUri: up.uri, mimeType: up.mimeType } });
      }
      try { fs.unlinkSync(uploadedFile.path); } catch(e) {}
    }
    
    clientParts.push(lastMessage);

    let confirmationMessages: string[] = [];
    let finalTxt = "";
    let audioBase64 = null;

    if (isAudio) {
      let rawModelName = process.env.GEMINI_MODEL_LIVE || "gemini-3.1-flash-live-preview";
      const modelName = rawModelName.startsWith("models/") ? rawModelName : `models/${rawModelName}`;
      console.log(`Connecting to Gemini Live API with model: ${modelName}`);
      
      const responseQueue: LiveServerMessage[] = [];
      let connectionClosed = false;
      let session: Session;
      
      const connectWithRetry = async (retries = 3): Promise<Session> => {
        for (let i = 0; i < retries; i++) {
          try {
            return await ai.live.connect({
              model: modelName,
              config,
              callbacks: {
                onmessage: (msg: LiveServerMessage) => responseQueue.push(msg),
                onclose: () => { connectionClosed = true; },
                onerror: (err: any) => { console.error("Gemini Live WebSocket Error:", err); connectionClosed = true; }
              }
            });
          } catch (e: any) {
            if (e.status === 429 || String(e).includes('429')) {
              if (i === retries - 1) throw e;
              const wait = Math.pow(2, i) * 2000;
              console.log(`Rate limit 429 atingido. Tentando novamente em ${wait}ms...`);
              await new Promise(r => setTimeout(r, wait));
            } else {
              throw e;
            }
          }
        }
        throw new Error("Max retries reached");
      };

      session = await connectWithRetry();

      async function waitMessage(): Promise<LiveServerMessage | null> {
        while (true) {
          const msg = responseQueue.shift();
          if (msg) return msg;
          if (connectionClosed) return null;
          await new Promise(r => setTimeout(r, 50));
        }
      }

      session.sendClientContent({ turns: clientParts });

      let done = false;
      const audioParts: string[] = [];
      let audioMimeType = "";

      while (!done) {
        const msg = await waitMessage();
        if (!msg) {
          console.warn("WebSocket closed before turnComplete.");
          break;
        }

        if (msg.serverContent?.modelTurn?.parts) {
          for (const part of msg.serverContent.modelTurn.parts) {
            if (part.text) finalTxt += part.text;
            if (part.inlineData) {
              audioParts.push(part.inlineData.data);
              audioMimeType = part.inlineData.mimeType;
            }
          }
        }

        if (msg.toolCall) {
          const functionResponses = [];
          for (const call of msg.toolCall.functionCalls) {
            const args = call.args as any;
            if (call.name === 'registrar_refeicao') {
              await prisma.mealEvent.create({ data: { carbs_g: Number(args.carbs_g), description: args.descricao, source: 'Chatbot' } });
              confirmationMessages.push(`✅ Refeição registrada: ${args.descricao} (${args.carbs_g}g carbo).`);
              functionResponses.push({ id: call.id, name: call.name, response: { result: "Success" } });
            } else if (call.name === 'registrar_insulina') {
              await prisma.insulinEvent.create({ data: { units: Number(args.units), type: args.tipo, source: 'Chatbot' } });
              confirmationMessages.push(`✅ Insulina registrada: ${args.units}U (${args.tipo}).`);
              functionResponses.push({ id: call.id, name: call.name, response: { result: "Success" } });
            } else if (call.name === 'registrar_contexto') {
              await prisma.contextEvent.create({ data: { event_type: args.tipo_evento, description: args.descricao, insight_id: null } });
              confirmationMessages.push(`✅ ${args.tipo_evento} salvo: ${args.descricao}`);
              functionResponses.push({ id: call.id, name: call.name, response: { result: "Success" } });
            } else if (call.name === 'consultar_base_dados_nutricional') {
              const ragResult = searchKnowledgeBase(args.alimento);
              functionResponses.push({ id: call.id, name: call.name, response: { result: ragResult } });
            } else {
              functionResponses.push({ id: call.id, name: call.name, response: { result: "Success" } });
            }
          }
          session.sendToolResponse({ functionResponses });
        }

        if (msg.serverContent?.turnComplete) {
          done = true;
        }
      }

      try { session.close(); } catch(e) {}

      if (audioParts.length > 0) {
        const wavBuffer = convertToWav(audioParts, audioMimeType);
        audioBase64 = wavBuffer.toString('base64');
      }

    } else {
      let rawModelName = process.env.GEMINI_MODEL || "gemini-3.6-flash";
      const modelName = rawModelName.startsWith("models/") ? rawModelName : `models/${rawModelName}`;
      console.log(`Calling Gemini API (generateContent) with model: ${modelName}`);

      const generateWithRetry = async (retries = 3) => {
        for (let i = 0; i < retries; i++) {
          try {
            return await ai.models.generateContent({
              model: modelName,
              contents: clientParts,
              config: {
                systemInstruction: context,
                tools: config.tools as any
              }
            });
          } catch (e: any) {
            if (e.status === 429 || String(e).includes('429')) {
              if (i === retries - 1) throw e;
              const wait = Math.pow(2, i) * 2000;
              console.log(`Rate limit 429 atingido. Tentando novamente em ${wait}ms...`);
              await new Promise(r => setTimeout(r, wait));
            } else {
              throw e;
            }
          }
        }
        throw new Error("Max retries reached");
      };

      const response = await generateWithRetry();

      if (response.functionCalls) {
        for (const call of response.functionCalls) {
          const args = call.args as any;
          if (call.name === 'registrar_refeicao') {
            await prisma.mealEvent.create({ data: { carbs_g: Number(args.carbs_g), description: args.descricao, source: 'Chatbot' } });
            confirmationMessages.push(`✅ Refeição registrada: ${args.descricao} (${args.carbs_g}g carbo).`);
          } else if (call.name === 'registrar_insulina') {
            await prisma.insulinEvent.create({ data: { units: Number(args.units), type: args.tipo, source: 'Chatbot' } });
            confirmationMessages.push(`✅ Insulina registrada: ${args.units}U (${args.tipo}).`);
          } else if (call.name === 'registrar_contexto') {
            await prisma.contextEvent.create({ data: { event_type: args.tipo_evento, description: args.descricao, insight_id: null } });
            confirmationMessages.push(`✅ ${args.tipo_evento} salvo: ${args.descricao}`);
          } else if (call.name === 'consultar_base_dados_nutricional') {
            // Em modo generateContent comum, apenas informamos que a consulta ocorreu
            const ragResult = searchKnowledgeBase(args.alimento);
            confirmationMessages.push(`🔍 Base de dados consultada para "${args.alimento}": Encontrado!`);
          }
        }
      }
      
      finalTxt = response.text || "";
    }

    if (confirmationMessages.length > 0) {
      finalTxt = confirmationMessages.join('\n\n') + '\n\n' + finalTxt;
    }

    return { text: finalTxt, audioBase64 };
  } catch (e: any) {
    const errorMsg = String(e);
    if (errorMsg.includes('429')) {
      return { text: "⚠️ Estou processando muitas informações agora ou atingimos o limite da API (429). Por favor, aguarde um minuto e tente novamente.", audioBase64: null };
    }
    if (errorMsg.toLowerCase().includes("token") || errorMsg.includes("400")) {
      return { text: "⚠️ Erro de tokens ou arquivo muito grande.", audioBase64: null };
    }
    return { text: `Erro de conexão com o cérebro IA: ${errorMsg}`, audioBase64: null };
  }
}

// ============================================
// Utilitários de Áudio (Fornecidos pelo usuário)
// ============================================

interface WavConversionOptions {
  numChannels: number,
  sampleRate: number,
  bitsPerSample: number
}

function convertToWav(rawData: string[], mimeType: string) {
  const options = parseMimeType(mimeType);
  const dataLength = rawData.reduce((a, b) => a + b.length, 0);
  const wavHeader = createWavHeader(dataLength, options);
  const buffer = Buffer.concat(rawData.map(data => Buffer.from(data, 'base64')));
  return Buffer.concat([wavHeader, buffer]);
}

function parseMimeType(mimeType: string) {
  const [fileType, ...params] = mimeType.split(';').map(s => s.trim());
  const [, format] = fileType.split('/');

  const options: Partial<WavConversionOptions> = {
    numChannels: 1,
    bitsPerSample: 16,
  };

  if (format && format.startsWith('L')) {
    const bits = parseInt(format.slice(1), 10);
    if (!isNaN(bits)) {
      options.bitsPerSample = bits;
    }
  }

  for (const param of params) {
    const [key, value] = param.split('=').map(s => s.trim());
    if (key === 'rate') {
      options.sampleRate = parseInt(value, 10);
    }
  }

  return options as WavConversionOptions;
}

function createWavHeader(dataLength: number, options: WavConversionOptions) {
  const { numChannels, sampleRate, bitsPerSample } = options;

  const byteRate = sampleRate * numChannels * bitsPerSample / 8;
  const blockAlign = numChannels * bitsPerSample / 8;
  const buffer = Buffer.alloc(44);

  buffer.write('RIFF', 0);                      // ChunkID
  buffer.writeUInt32LE(36 + dataLength, 4);     // ChunkSize
  buffer.write('WAVE', 8);                      // Format
  buffer.write('fmt ', 12);                     // Subchunk1ID
  buffer.writeUInt32LE(16, 16);                 // Subchunk1Size (PCM)
  buffer.writeUInt16LE(1, 20);                  // AudioFormat (1 = PCM)
  buffer.writeUInt16LE(numChannels, 22);        // NumChannels
  buffer.writeUInt32LE(sampleRate, 24);         // SampleRate
  buffer.writeUInt32LE(byteRate, 28);           // ByteRate
  buffer.writeUInt16LE(blockAlign, 32);         // BlockAlign
  buffer.writeUInt16LE(bitsPerSample, 34);      // BitsPerSample
  buffer.write('data', 36);                     // Subchunk2ID
  buffer.writeUInt32LE(dataLength, 40);         // Subchunk2Size

  return buffer;
}
