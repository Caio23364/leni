import fs from 'fs';
import path from 'path';
const pdf = require('pdf-parse');

const docsDir = path.join(__dirname, '..', 'docs');
const outputTxt = path.join(docsDir, 'knowledge_base.txt');

async function extractTextFromPdf(pdfPath: string): Promise<string> {
    const dataBuffer = fs.readFileSync(pdfPath);
    try {
        const data = await pdf(dataBuffer);
        return data.text;
    } catch (err) {
        console.error(`Erro ao ler PDF ${pdfPath}:`, err);
        return "";
    }
}

async function run() {
    console.log("Iniciando extração de texto dos PDFs...");
    let fullText = "";

    if (!fs.existsSync(docsDir)) {
        console.error("Pasta docs/ não encontrada!");
        return;
    }

    const files = fs.readdirSync(docsDir);
    for (const file of files) {
        if (file.toLowerCase().endsWith('.pdf')) {
            console.log(`Extraindo: ${file}`);
            const text = await extractTextFromPdf(path.join(docsDir, file));
            fullText += `\n\n--- DOCUMENTO: ${file} ---\n\n` + text;
        }
    }

    const tacoDir = path.join(docsDir, 'taco');
    if (fs.existsSync(tacoDir)) {
        const tacoFiles = fs.readdirSync(tacoDir);
        for (const file of tacoFiles) {
            if (file.toLowerCase().endsWith('.pdf')) {
                console.log(`Extraindo: taco/${file}`);
                const text = await extractTextFromPdf(path.join(tacoDir, file));
                fullText += `\n\n--- DOCUMENTO: taco/${file} ---\n\n` + text;
            }
        }
    }

    fs.writeFileSync(outputTxt, fullText, 'utf8');
    console.log(`Concluído! ${fullText.length} caracteres extraídos para knowledge_base.txt`);
}

run();
