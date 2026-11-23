import fs from 'fs';
import path from 'path';

const kbPath = path.join(__dirname, '..', '..', 'docs', 'knowledge_base.txt');

export function searchKnowledgeBase(query: string, contextSize: number = 300): string {
    if (!fs.existsSync(kbPath)) {
        return "Base de conhecimento não encontrada. Não é possível consultar a tabela nutricional local.";
    }
    
    const text = fs.readFileSync(kbPath, 'utf8');
    const lowerText = text.toLowerCase();
    const lowerQuery = query.toLowerCase();
    
    let index = lowerText.indexOf(lowerQuery);
    if (index === -1) {
        return `Nenhuma informação encontrada para o termo "${query}". Use o Google Search ou conhecimento geral.`;
    }
    
    let results = [];
    let count = 0;
    const maxResults = 3;
    
    while (index !== -1 && count < maxResults) {
        const start = Math.max(0, index - contextSize);
        const end = Math.min(text.length, index + query.length + contextSize);
        let snippet = text.substring(start, end).replace(/\n+/g, ' ');
        results.push(`[...${snippet}...]`);
        
        index = lowerText.indexOf(lowerQuery, index + query.length);
        count++;
    }
    
    return `Resultados locais (Tabela Nutricional TACO/etc) para "${query}":\n` + results.join("\n\n");
}
