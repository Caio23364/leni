import os
from pypdf import PdfReader

docs_dir = os.path.join(os.path.dirname(__file__), '..', 'docs')
output_txt = os.path.join(docs_dir, 'knowledge_base.txt')

def extract_pdf(pdf_path):
    try:
        reader = PdfReader(pdf_path)
        text = ""
        for page in reader.pages:
            t = page.extract_text()
            if t:
                text += t + "\n"
        return text
    except Exception as e:
        print(f"Error reading {pdf_path}: {e}")
        return ""

def run():
    print("Iniciando extracao de PDFs com pypdf...")
    full_text = ""
    
    for file in os.listdir(docs_dir):
        if file.lower().endswith(".pdf"):
            print(f"Extraindo: {file}")
            text = extract_pdf(os.path.join(docs_dir, file))
            full_text += f"\n\n--- DOCUMENTO: {file} ---\n\n" + text

    taco_dir = os.path.join(docs_dir, 'taco')
    if os.path.exists(taco_dir):
        for file in os.listdir(taco_dir):
            if file.lower().endswith(".pdf"):
                print(f"Extraindo: taco/{file}")
                text = extract_pdf(os.path.join(taco_dir, file))
                full_text += f"\n\n--- DOCUMENTO: taco/{file} ---\n\n" + text

    with open(output_txt, 'w', encoding='utf-8') as f:
        f.write(full_text)
    print(f"Concluido! {len(full_text)} caracteres escritos em knowledge_base.txt")

if __name__ == "__main__":
    run()
