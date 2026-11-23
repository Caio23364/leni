window.addEventListener('DOMContentLoaded', async () => {
    // Load theme
    const savedTheme = localStorage.getItem('theme');
    if (savedTheme === 'dark') {
        document.body.setAttribute('data-theme', 'dark');
        const meta = document.getElementById('theme-color-meta');
        if(meta) meta.setAttribute('content', '#0f172a');
        const btn = document.getElementById('theme-toggle-btn');
        if(btn) btn.innerHTML = '<i class="fas fa-sun"></i> Desligar';
    }

    initApp();
    checkSickDay();
});

// Aba
function switchTab(tabId, event) {
    document.querySelectorAll('.tab-content').forEach(el => el.classList.add('hidden'));
    document.querySelectorAll('.tab-btn').forEach(el => el.classList.remove('active'));
    
    document.getElementById(`tab-${tabId}`).classList.remove('hidden');
    if(event) event.currentTarget.classList.add('active');
    
    if (tabId === 'settings') {
        fetchSettings();
        fetchProfile();
    }
}

// Sick Day Rule Mode
function checkSickDay() {
    const sickDayExpires = localStorage.getItem('sickDayExpires');
    if(sickDayExpires && new Date().getTime() < parseInt(sickDayExpires)) {
        document.getElementById('sick-day-banner').classList.remove('hidden');
    } else {
        document.getElementById('sick-day-banner').classList.add('hidden');
    }
}

function toggleTheme() {
    const isDark = document.body.getAttribute('data-theme') === 'dark';
    const btn = document.getElementById('theme-toggle-btn');
    const meta = document.getElementById('theme-color-meta');
    
    if (isDark) {
        document.body.removeAttribute('data-theme');
        localStorage.setItem('theme', 'light');
        if(meta) meta.setAttribute('content', '#f8fafc');
        if(btn) btn.innerHTML = '<i class="fas fa-moon"></i> Ligar';
    } else {
        document.body.setAttribute('data-theme', 'dark');
        localStorage.setItem('theme', 'dark');
        if(meta) meta.setAttribute('content', '#0f172a');
        if(btn) btn.innerHTML = '<i class="fas fa-sun"></i> Desligar';
    }
    
    // Atualiza o gráfico se ele já existir
    if (window.lastChartData) {
        renderChart(window.lastChartData.history, window.lastChartData.prediction, window.lastChartData.insulins, window.lastChartData.meals);
    }
}

function activateSickDay() {
    // Validade de 24 horas conforme acordado
    const expires = new Date().getTime() + (24 * 60 * 60 * 1000); 
    localStorage.setItem('sickDayExpires', expires);
    checkSickDay();
}

window.performSync = async function() {
    const syncStatus = document.getElementById('sync-status');
    if(syncStatus) syncStatus.classList.remove('hidden');
    
    try {
        await fetch('/api/sync', { method: 'POST' });
        // Recarrega os dados visuais logo após puxar da nuvem
        await Promise.all([
            fetchDashboard(),
            fetchChartData(),
            fetchTimeline()
        ]);
    } catch(e) {
        console.error("Erro na sincronização", e);
    }
    
    if(syncStatus) syncStatus.classList.add('hidden');
}

async function initApp() {
    // Puxa da nuvem Libre primeiro silenciosamente
    await performSync();
    
    // Insights carrega só após termos os novos dados
    await fetchInsights();

    // Polling contínuo: Sincroniza automaticamente a cada 5 minutos
    setInterval(() => {
        performSync();
    }, 5 * 60 * 1000);
}

async function fetchDashboard() {
    try {
        const response = await fetch('/api/dashboard');
        const data = await response.json();
        
        // Alerta de Atraso Fisiológico (Lag Time)
        if (data.lag_time && data.lag_time.warning) {
            document.getElementById('lag-time-warning').classList.remove('hidden');
        }

        if (data.metrics) {
            const tir = data.metrics.tir || 0;
            const cv = data.metrics.cv || 0;
            
            document.getElementById('tir-value').innerText = tir;
            document.getElementById('cv-value').innerText = cv;
            
            // Lógica de cores baseada em thresholds clínicos
            const cardTir = document.getElementById('card-tir');
            if(tir >= 70) cardTir.classList.add('bg-green');
            else cardTir.classList.remove('bg-green');
            
            const cvStatus = document.getElementById('cv-status');
            if(cv >= 36) {
                cvStatus.innerText = 'Instável';
                cvStatus.className = 'status-label bg-yellow';
            } else {
                cvStatus.innerText = 'Estável';
                cvStatus.className = 'status-label bg-green';
            }
            
            // O que Aconteceu? (Tradução narrativa)
            const narrative = document.getElementById('narrative-text');
            if(cv >= 36) {
                narrative.innerText = "Sua variabilidade glicêmica está alta (>36%). Isso indica que sua glicose tem subido e descido bruscamente. Atenção ao registro de refeições e insulina para descobrir o padrão.";
            } else if (tir >= 70) {
                narrative.innerText = "Ótimo trabalho! Você tem mantido sua glicose a maior parte do tempo na faixa saudável. O padrão de hoje demonstra estabilidade e controle.";
            } else {
                narrative.innerText = "Seu tempo no alvo está menor que 70%. Ajustes cirúrgicos na alimentação ou na insulina basal, sempre com médico, podem te colocar de volta nos trilhos.";
            }
        }
        
        if (data.advanced_metrics) {
            const adv = data.advanced_metrics;
            document.getElementById('highs-value').innerText = adv.highs_24h || 0;
            document.getElementById('lows-value').innerText = adv.lows_24h || 0;
            document.getElementById('raia-tir-value').innerText = adv.tir_streak_formatted || '0m';
            document.getElementById('days-70-value').innerText = adv.days_tir_70_streak || 0;
            document.getElementById('total-carbs-value').innerText = adv.total_carbs || 0;
            document.getElementById('total-insulin-value').innerText = adv.total_insulin || 0;
        }
        
        // Active Insulin Display
        if (data.active_insulin && data.active_insulin.activeUnits > 0) {
            document.getElementById('active-insulin-badge').style.display = 'block';
            document.getElementById('iob-value').innerText = data.active_insulin.activeUnits;
            document.getElementById('iob-time').innerText = data.active_insulin.durationLeft;
        } else {
            document.getElementById('active-insulin-badge').style.display = 'none';
        }
    } catch (e) { console.error(e); }
}

async function fetchChartData() {
    try {
        const response = await fetch('/api/chart-data');
        const data = await response.json();
        
        if (data.history && data.history.length > 0) {
            window.lastChartData = data;
            const history = data.history;
            const lastReading = history[history.length - 1];
            document.getElementById('current-value').innerText = lastReading.value;
            
            // ROC Arrow logic
            const trend = document.getElementById('current-trend');
            if (lastReading.trend_arrow) {
                const arrowMap = {
                    1: '↓',
                    2: '↘',
                    3: '→',
                    4: '↗',
                    5: '↑'
                };
                trend.innerText = arrowMap[lastReading.trend_arrow] || '→';
            } else if(history.length > 1) {
                const prevReading = history[history.length - 2];
                const diff = lastReading.value - prevReading.value;
                if(diff > 3) trend.innerText = '↑';
                else if(diff > 1) trend.innerText = '↗';
                else if(diff < -3) trend.innerText = '↓';
                else if(diff < -1) trend.innerText = '↘';
                else trend.innerText = '→';
            }
            
            // Renderiza o gráfico com a Nuvem Probabilística
            renderChart(history, data.prediction, data.insulins, data.meals);
            // Renderiza o histórico contínuo
            if (typeof renderHistoryList === 'function') {
                renderHistoryList(history);
            }
        }
    } catch (e) { console.error(e); }
}

async function fetchInsights() {
    try {
        const response = await fetch('/api/insights');
        const data = await response.json();
        
        const container = document.getElementById('insights-container');
        container.innerHTML = '';
        
        if (data.insights && data.insights.length > 0) {
            data.insights.forEach(insight => {
            const div = document.createElement('div');
            div.className = 'insight-card';
            div.id = `insight-${insight.id}`;
            
            let buttonsHtml = insight.options.map(opt => 
                `<button class="action-btn" onclick="handleInsightAction(${insight.id}, '${opt}', this)">${opt}</button>`
            ).join('');

            div.innerHTML = `
                <p>${insight.text}</p>
                <div class="insight-actions">
                    ${buttonsHtml}
                </div>
            `;
            container.appendChild(div);
        });
        }
    } catch (e) { console.error(e); }
}

async function fetchTimeline() {
    try {
        const response = await fetch('/api/timeline');
        const data = await response.json();
        const container = document.getElementById('timeline-container');
        container.innerHTML = '';
        
        if(data.events && data.events.length > 0) {
            data.events.forEach(ev => {
                const date = new Date(ev.timestamp);
                const timeStr = `${date.getHours().toString().padStart(2, '0')}:${date.getMinutes().toString().padStart(2, '0')}`;
                
                const deleteBtn = (ev.id && ev.category) ? 
                    `<button class="delete-btn" onclick="deleteEvent('${ev.category}', ${ev.id})" title="Remover"><i class="fas fa-trash"></i></button>` : '';

                container.innerHTML += `
                    <div class="timeline-item">
                        <div style="display:flex; justify-content:space-between; width:100%; align-items:center;">
                            <div class="info">
                                <span class="title">${ev.type} <span style="font-weight:400; color:var(--text-muted); font-size:0.85rem">às ${timeStr}</span></span>
                                ${ev.desc ? `<span class="desc">${ev.desc}</span>` : ''}
                            </div>
                            <div style="display:flex; align-items:center; gap:8px;">
                                ${ev.source === 'Importado automaticamente' ? `<span class="source">Passivo</span>` : ''}
                                ${deleteBtn}
                            </div>
                        </div>
                    </div>
                `;
            });
        } else {
             container.innerHTML = '<p style="color:var(--text-muted); text-align:center;">Nenhum evento registrado ainda.</p>';
        }
    } catch(e) { console.error(e); }
}

// UX Conversacional (Progressive Profiling)
window.handleInsightAction = async function(id, option, btnElement) {
    // Busca o card inteiro
    const card = btnElement.closest('.insight-card');
    
    // Mostra animação de loading no botão
    const originalText = btnElement.innerText;
    btnElement.innerText = 'Salvando...';
    btnElement.disabled = true;

    try {
        await fetch('/api/events', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ insight_id: id, answer: option, description: "Respondido via Card de Insight" })
        });
        
        // Remove com fade
        if(card) {
            card.classList.add('fade-out');
            setTimeout(() => card.remove(), 300);
        }
        
    } catch(e) {
        btnElement.innerText = 'Erro';
        console.error("Erro ao salvar ação", e);
    }
}

window.submitTextInsight = function(id, answer) {
    const desc = document.getElementById(`input-${id}`).value;
    sendEvent(id, answer, desc);
}

async function sendEvent(insightId, answer, description = null) {
    try {
        await fetch('/api/events', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ insight_id: insightId, answer: answer, description: description })
        });
        
        const card = document.getElementById(`insight-${insightId}`);
        card.innerHTML = `<p style="color:var(--success); margin:0; font-weight:600;">✅ Entendido, motor ajustado.</p>`;
        setTimeout(() => card.remove(), 2500);
        
        // Atualiza a timeline refletindo a nova anotação
        fetchTimeline(); 
    } catch (e) { console.error(e); }
}

window.deleteEvent = async function(category, id) {
    if (!confirm("Tem certeza que deseja remover este registro?")) return;
    
    try {
        const response = await fetch(`/api/events/${category}/${id}`, { method: 'DELETE' });
        const data = await response.json();
        
        if (data.status === 'success') {
            await Promise.all([
                fetchDashboard(),
                fetchChartData(),
                fetchTimeline()
            ]);
        } else {
            alert("Erro ao remover o registro.");
        }
    } catch(e) {
        console.error(e);
        alert("Erro de conexão.");
    }
}

let glucoseChartInstance = null;

// Chart.js renderizando Previsão Probabilística
function renderChart(history, prediction, insulins, meals) {
    if (glucoseChartInstance) {
        glucoseChartInstance.destroy();
    }
    
    const ctx = document.getElementById('glucoseChart').getContext('2d');
    
    const isDark = document.body.getAttribute('data-theme') === 'dark';
    const textColor = isDark ? '#cbd5e1' : '#64748b';
    const gridColor = isDark ? 'rgba(255, 255, 255, 0.05)' : 'rgba(0, 0, 0, 0.05)';
    
    const labels = history.map(d => {
        const date = new Date(d.timestamp);
        return `${date.getHours().toString().padStart(2, '0')}:${date.getMinutes().toString().padStart(2, '0')}`;
    });
    
    // Filtra valores normais (is_error = false/undefined)
    const validValues = history.map(d => d.is_error ? null : d.value);
    
    // Filtra erros do sensor (is_error = true)
    const errorValues = history.map(d => d.is_error ? d.value : null);

    // Mapeamento futuro (simulação de probabilidade cônica)
    const predLabels = prediction ? prediction.map(d => {
        const date = new Date(d.timestamp);
        return `${date.getHours().toString().padStart(2, '0')}:${date.getMinutes().toString().padStart(2, '0')}`;
    }) : [];
    
    const allLabels = [...labels, ...predLabels];
    
    const dataHistory = [...validValues, ...Array(predLabels.length).fill(null)];
    const dataErrors = [...errorValues, ...Array(predLabels.length).fill(null)];
    
    let predMin = Array(labels.length).fill(null);
    let predMax = Array(labels.length).fill(null);
    
    if(prediction && prediction.length > 0) {
        // Encontra o último valor válido para ancorar a predição
        let lastValidVal = null;
        for (let i = validValues.length - 1; i >= 0; i--) {
            if (validValues[i] !== null) {
                lastValidVal = validValues[i];
                break;
            }
        }
        
        // Ponto de origem da nuvem cônica (ancorado no último valor real)
        predMin[labels.length - 1] = lastValidVal;
        predMax[labels.length - 1] = lastValidVal;
        
        prediction.forEach(p => {
            predMin.push(p.min);
            predMax.push(p.max);
        });
    }

    const insulinData = Array(allLabels.length).fill(null);
    if (insulins) {
        insulins.forEach(ins => {
            const insTime = new Date(ins.timestamp).getTime();
            let closestIdx = -1;
            let minDiff = Infinity;
            history.forEach((h, idx) => {
                const diff = Math.abs(new Date(h.timestamp).getTime() - insTime);
                if (diff < minDiff) { minDiff = diff; closestIdx = idx; }
            });
            if (closestIdx !== -1 && minDiff < 30 * 60000) {
                insulinData[closestIdx] = 240; // Topo do gráfico
            }
        });
    }

    const mealData = Array(allLabels.length).fill(null);
    if (meals) {
        meals.forEach(m => {
            const mTime = new Date(m.timestamp).getTime();
            let closestIdx = -1;
            let minDiff = Infinity;
            history.forEach((h, idx) => {
                const diff = Math.abs(new Date(h.timestamp).getTime() - mTime);
                if (diff < minDiff) { minDiff = diff; closestIdx = idx; }
            });
            if (closestIdx !== -1 && minDiff < 30 * 60000) {
                mealData[closestIdx] = 240; // Topo do gráfico, pode sobrepor, mas ok para MVP
            }
        });
    }

    glucoseChartInstance = new Chart(ctx, {
        type: 'line',
        data: {
            labels: allLabels,
            datasets: [
                {
                    label: 'Previsão Máx',
                    data: predMax,
                    borderColor: 'transparent',
                    backgroundColor: 'rgba(99, 102, 241, 0.12)', // Cor primária transparente (nuvem)
                    pointRadius: 0,
                    fill: '+1', // Liga o Max ao Min, preenchendo a área entre eles
                    tension: 0.4
                },
                {
                    label: 'Previsão Mín',
                    data: predMin,
                    borderColor: 'transparent',
                    backgroundColor: 'transparent',
                    pointRadius: 0,
                    fill: false,
                    tension: 0.4
                },
                {
                    label: 'Histórico',
                    data: dataHistory,
                    borderColor: '#6366f1',
                    borderWidth: 3,
                    pointRadius: 0,
                    pointHoverRadius: 6,
                    fill: false,
                    spanGaps: true,
                    tension: 0.4
                },
                {
                    label: 'Erro do Sensor',
                    data: dataErrors,
                    borderColor: 'rgba(148, 163, 184, 0.5)',
                    backgroundColor: 'rgba(148, 163, 184, 0.2)',
                    pointRadius: 5,
                    pointHoverRadius: 8,
                    pointStyle: 'crossRot',
                    borderWidth: 2,
                    showLine: false
                },
                {
                    label: 'Insulina',
                    data: insulinData,
                    borderColor: 'var(--primary)',
                    backgroundColor: 'var(--primary)',
                    pointRadius: 5,
                    pointHoverRadius: 7,
                    pointStyle: 'triangle',
                    showLine: false
                },
                {
                    label: 'Refeição',
                    data: mealData,
                    borderColor: 'var(--success)',
                    backgroundColor: 'var(--success)',
                    pointRadius: 5,
                    pointHoverRadius: 7,
                    pointStyle: 'circle',
                    showLine: false
                }
            ]
        },
        options: {
            responsive: true,
            maintainAspectRatio: false,
            interaction: { mode: 'nearest', intersect: true },
            plugins: { 
                legend: { display: false },
                tooltip: {
                    callbacks: {
                        label: function(context) {
                            if (context.dataset.label === 'Insulina') return 'Insulina Registrada';
                            if (context.dataset.label === 'Refeição') return 'Refeição Registrada';
                            return context.dataset.label + ': ' + context.parsed.y;
                        }
                    }
                }
            },
            onClick: async (e, elements, chart) => {
                if (elements && elements.length > 0) {
                    const el = elements[0];
                    const index = el.index;
                    if (index < history.length) {
                        const reading = history[index];
                        const dateStr = new Date(reading.timestamp).toLocaleTimeString([], {hour: '2-digit', minute:'2-digit'});
                        if (reading.is_error) {
                            if (confirm(`Restaurar a leitura ignorada de ${reading.value} mg/dL às ${dateStr}?`)) {
                                await toggleError(reading.id, false);
                            }
                        } else {
                            if (confirm(`Marcar a leitura de ${reading.value} mg/dL às ${dateStr} como ERRO de sensor?`)) {
                                await toggleError(reading.id, true);
                            }
                        }
                    }
                }
            },
            scales: {
                x: {
                    grid: { display: false },
                    ticks: { maxTicksLimit: 6, color: textColor, font: {family: 'Outfit'} }
                },
                y: {
                    min: 40, max: 250,
                    grid: { color: gridColor },
                    ticks: { color: textColor, font: {family: 'Outfit'} }
                }
            }
        },
        plugins: [{
            id: 'targetRange',
            beforeDraw: (chart) => {
                const { ctx, chartArea: { top, bottom, left, right }, scales: { y } } = chart;
                ctx.save();
                const y180 = y.getPixelForValue(180);
                const y70 = y.getPixelForValue(70);
                
                // Retângulo verde indicando Faixa Alvo
                ctx.fillStyle = 'rgba(16, 185, 129, 0.06)'; 
                ctx.fillRect(left, Math.max(y180, top), right - left, Math.min(y70, bottom) - Math.max(y180, top));
                ctx.restore();
            }
        }]
    });
}

// Lógica da Inteligência Artificial (Chatbot)
window.handleChatKeyPress = function(e) {
    if (e.key === 'Enter') {
        sendChatMessage();
    }
}

let chatHistory = [];
let mediaRecorder;
let audioChunks = [];
let isRecording = false;
let isCancelled = false;

// Variáveis para o visualizador
let audioContext, analyser, dataArray, sourceNode, animationId;

function startVisualizer(stream) {
    const canvas = document.getElementById('audio-visualizer');
    canvas.style.display = 'block';
    const ctx = canvas.getContext('2d');
    
    // Ajustar tamanho do canvas
    canvas.width = canvas.offsetWidth;
    canvas.height = canvas.offsetHeight;
    
    audioContext = new (window.AudioContext || window.webkitAudioContext)();
    analyser = audioContext.createAnalyser();
    sourceNode = audioContext.createMediaStreamSource(stream);
    sourceNode.connect(analyser);
    
    analyser.fftSize = 256;
    const bufferLength = analyser.frequencyBinCount;
    dataArray = new Uint8Array(bufferLength);
    
    function draw() {
        animationId = requestAnimationFrame(draw);
        analyser.getByteFrequencyData(dataArray);
        
        ctx.clearRect(0, 0, canvas.width, canvas.height);
        
        const barWidth = (canvas.width / bufferLength) * 2.5;
        let x = 0;
        
        for (let i = 0; i < bufferLength; i++) {
            const barHeight = dataArray[i] / 2;
            ctx.fillStyle = `rgb(${barHeight + 100}, 50, 250)`;
            ctx.fillRect(x, canvas.height - barHeight, barWidth, barHeight);
            x += barWidth + 2;
        }
    }
    draw();
}

function stopVisualizer() {
    const canvas = document.getElementById('audio-visualizer');
    canvas.style.display = 'none';
    if (animationId) cancelAnimationFrame(animationId);
    if (audioContext) audioContext.close();
}

window.cancelRecording = function() {
    if (isRecording) {
        isCancelled = true;
        mediaRecorder.stop();
        mediaRecorder.stream.getTracks().forEach(t => t.stop());
        isRecording = false;
        
        const micBtn = document.getElementById('mic-btn');
        const cancelBtn = document.getElementById('cancel-mic-btn');
        const input = document.getElementById('chat-input');
        
        micBtn.style.color = 'var(--primary)';
        micBtn.classList.remove('animate__animated', 'animate__pulse', 'animate__infinite');
        cancelBtn.style.display = 'none';
        input.placeholder = "Pergunte ou anexe dados...";
        stopVisualizer();
        audioChunks = [];
    }
}

window.toggleRecording = async function() {
    const micBtn = document.getElementById('mic-btn');
    const cancelBtn = document.getElementById('cancel-mic-btn');
    const input = document.getElementById('chat-input');
    
    if (!isRecording) {
        try {
            const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
            mediaRecorder = new MediaRecorder(stream);
            isCancelled = false;
            mediaRecorder.start();
            isRecording = true;
            micBtn.style.color = 'red';
            micBtn.classList.add('animate__animated', 'animate__pulse', 'animate__infinite');
            cancelBtn.style.display = 'inline-block';
            input.placeholder = "Gravando áudio...";
            
            startVisualizer(stream);
            
            mediaRecorder.ondataavailable = e => {
                audioChunks.push(e.data);
            };
            
            mediaRecorder.onstop = () => {
                const audioBlob = new Blob(audioChunks, { type: 'audio/webm' });
                audioChunks = [];
                stopVisualizer();
                
                if (!isCancelled) {
                    sendChatMessage(audioBlob);
                }
            };
        } catch(e) {
            alert("Permissão de microfone negada ou não suportada.");
        }
    } else {
        mediaRecorder.stop();
        mediaRecorder.stream.getTracks().forEach(t => t.stop());
        isRecording = false;
        micBtn.style.color = 'var(--primary)';
        micBtn.classList.remove('animate__animated', 'animate__pulse', 'animate__infinite');
        cancelBtn.style.display = 'none';
        input.placeholder = "Pergunte ou anexe dados...";
        stopVisualizer();
    }
}

window.sendChatMessage = async function(audioBlob = null) {
    const input = document.getElementById('chat-input');
    const fileInput = document.getElementById('chat-file');
    const cameraInput = document.getElementById('chat-camera');
    const msg = input.value.trim();
    const file = audioBlob || fileInput.files[0] || cameraInput.files[0];
    
    if(!msg && !file) return;
    
    // Insere msg do user na tela
    let userMsg = msg;
    if (audioBlob) {
        const url = URL.createObjectURL(audioBlob);
        userMsg += `<br><audio controls src="${url}" style="height: 35px; margin-top: 6px; max-width: 220px; border-radius: 18px; outline: none;"></audio>`;
    } else if (file) {
        userMsg += `<br><i>[📎 Anexo: ${file.name}]</i>`;
    }
    appendChatMessage('user', userMsg || 'Enviando áudio/arquivo...');
    
    chatHistory.push({ role: 'user', content: msg || "Por favor, analise este documento." });
    
    input.value = '';
    fileInput.value = ''; // Limpa o anexo do input
    cameraInput.value = ''; // Limpa a camera
    
    // Placeholder Bot (Digitando...)
    const typingId = 'typing-' + Date.now();
    appendChatMessage('bot', '<span class="spinner" style="display:inline-block; border-color:#cbd5e1; border-top-color:#64748b; width:12px; height:12px;"></span> Analisando...', typingId);
    
    // Preparar dados como Form Data para suportar Arquivos
    const formData = new FormData();
    formData.append('history', JSON.stringify(chatHistory));
    if (audioBlob) {
        formData.append('file', audioBlob, 'audio.webm');
    } else if (file) {
        formData.append('file', file);
    }
    
    try {
        const response = await fetch('/api/chat', {
            method: 'POST',
            body: formData
            // Omitir Content-Type para o navegador setar o boundary multipart corretamente
        });
        const data = await response.json();
        
        // Remove typing
        document.getElementById(typingId).remove();
        
        // Insere resposta do bot e atualiza histórico local
        chatHistory.push({ role: 'model', content: data.response });
        appendChatMessage('bot', data.response);
        
        // Tocar áudio Live caso exista
        if (data.audio) {
            const audio = new Audio("data:audio/wav;base64," + data.audio);
            audio.play();
        }
        
    } catch(e) {
        document.getElementById(typingId).remove();
        appendChatMessage('bot', 'Desculpe, ocorreu um erro de conexão com meu cérebro analítico ao processar o anexo/mensagem.');
    }
}

function appendChatMessage(role, text, id=null) {
    const history = document.getElementById('chat-history');
    
    // Converte Markdown básico (negrito e itálico) e quebras de linha
    let formattedText = text
        .replace(/\*\*(.*?)\*\*/g, '<strong>$1</strong>')
        .replace(/\*(.*?)\*/g, '<em>$1</em>');
        
    // Se for o bot, tenta quebrar em mensagens menores por duplas quebras de linha
    let parts = (role === 'bot') ? formattedText.split('\n\n').filter(p => p.trim() !== '') : [formattedText];

    parts.forEach((part, index) => {
        const div = document.createElement('div');
        div.className = `chat-message ${role} animate__animated animate__fadeInUp`;
        if(id && index === 0) div.id = id;
        
        div.innerHTML = `<div class="msg-bubble">${part.replace(/\n/g, '<br>')}</div>`;
        
        if (role === 'bot' && index > 0) {
            // Adiciona atraso simulando digitação para as mensagens sequenciais
            div.style.animationDelay = `${index * 0.4}s`;
            div.style.opacity = '0';
            setTimeout(() => {
                div.style.opacity = '1';
                history.appendChild(div);
                history.scrollTop = history.scrollHeight;
            }, index * 400);
        } else {
            history.appendChild(div);
            history.scrollTop = history.scrollHeight;
        }
    });
}

// Histórico Contínuo
function renderHistoryList(history) {
    const container = document.getElementById('history-container');
    if (!container) return;
    container.innerHTML = '';
    
    // Pega as últimas 50 leituras para não pesar a DOM, exibindo a mais recente primeiro
    const reversedHistory = [...history].reverse().slice(0, 50);
    
    reversedHistory.forEach((r, index) => {
        const date = new Date(r.timestamp);
        const timeStr = `${date.getHours().toString().padStart(2, '0')}:${date.getMinutes().toString().padStart(2, '0')}`;
        
        let valClass = 'target';
        if (r.value > 180) valClass = r.value > 250 ? 'very-high' : 'high';
        else if (r.value < 70) valClass = 'low';
        
        const arrowMap = { 1: '↓', 2: '↘', 3: '→', 4: '↗', 5: '↑' };
        const arrow = r.trend_arrow ? (arrowMap[r.trend_arrow] || '→') : '→';
        
        // Adiciona um atraso na animação para efeito de cascata
        const animDelay = (index * 0.05).toFixed(2);
        
        container.innerHTML += `
            <div class="history-item animate__animated animate__fadeInUp" style="animation-delay: ${animDelay}s; cursor: pointer;" onclick="toggleErrorFromHistory(${r.id}, ${r.is_error ? 'true' : 'false'}, ${Math.round(r.value)}, '${timeStr}')">
                <span class="time" ${r.is_error ? 'style="text-decoration: line-through; opacity: 0.5;"' : ''}>${timeStr}</span>
                <div class="val-wrapper">
                    <span class="val ${r.is_error ? '' : valClass}" ${r.is_error ? 'style="text-decoration: line-through; color: #64748b;"' : ''}>${Math.round(r.value)}</span>
                    <span class="arrow" ${r.is_error ? 'style="display:none;"' : ''}>${arrow}</span>
                </div>
            </div>
        `;
    });
}

window.toggleErrorFromHistory = async function(id, isError, value, timeStr) {
    if (isError) {
        if (confirm(`Restaurar a leitura ignorada de ${value} mg/dL às ${timeStr}?`)) {
            await toggleError(id, false);
        }
    } else {
        if (confirm(`Marcar a leitura de ${value} mg/dL às ${timeStr} como ERRO de sensor?`)) {
            await toggleError(id, true);
        }
    }
}

// Calibração Manual (Para quem não tem CGM ou quer corrigir)
window.promptCalibration = async function() {
    const valueStr = prompt("Insira o valor da glicemia atual (mg/dL) para calibração manual:");
    if (!valueStr) return;
    
    const value = parseInt(valueStr, 10);
    if (isNaN(value) || value < 20 || value > 600) {
        alert("Valor inválido.");
        return;
    }
    
    try {
        await fetch('/api/calibrate', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ value: value })
        });
        
        // Força sincronização e atualização visual
        await performSync();
    } catch(e) {
        alert("Erro ao salvar calibração.");
        console.error(e);
    }
}

window.fetchProfile = async function() {
    try {
        const response = await fetch('/api/profile');
        const data = await response.json();
        document.getElementById('set-profile-age').value = data.age || '';
        document.getElementById('set-profile-weight').value = data.weight || '';
    } catch(e) { console.error("Erro ao buscar perfil", e); }
}

window.saveProfile = async function() {
    const age = document.getElementById('set-profile-age').value;
    const weight = document.getElementById('set-profile-weight').value;
    const btn = event.currentTarget;
    const originalText = btn.innerHTML;
    
    btn.innerHTML = 'Salvando...';
    btn.disabled = true;

    try {
        const response = await fetch('/api/profile', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ age, weight })
        });
        const result = await response.json();
        
        if (result.status === 'success') {
            btn.innerHTML = '✅ Salvo!';
            setTimeout(() => { btn.innerHTML = originalText; btn.disabled = false; }, 2000);
        } else {
            alert('Erro ao salvar perfil.');
            btn.innerHTML = originalText;
            btn.disabled = false;
        }
    } catch (e) {
        alert('Erro de conexão ao salvar perfil.');
        btn.innerHTML = originalText;
        btn.disabled = false;
    }
}

// Configurações e .env Dinâmico
window.fetchSettings = async function() {
    try {
        const response = await fetch('/api/settings');
        const data = await response.json();
        
        document.getElementById('set-libre-email').value = data.LIBRE_EMAIL || '';
        document.getElementById('set-libre-pass').value = data.LIBRE_PASSWORD || '';
        document.getElementById('set-libre-region').value = data.LIBRE_REGION || 'BR';
        document.getElementById('set-gemini-key').value = data.GEMINI_API_KEY || '';
        document.getElementById('set-gemini-model').value = data.GEMINI_MODEL || 'gemini-3.6-flash';
        
        const notifyEnabled = (data.NOTIFICATIONS_ENABLED !== 'false');
        document.getElementById('set-notifications').checked = notifyEnabled;
        
    } catch(e) { console.error("Erro ao buscar configs", e); }
}

window.saveSettings = async function() {
    const payload = {
        LIBRE_EMAIL: document.getElementById('set-libre-email').value.trim(),
        LIBRE_PASSWORD: document.getElementById('set-libre-pass').value.trim(),
        LIBRE_REGION: document.getElementById('set-libre-region').value,
        GEMINI_API_KEY: document.getElementById('set-gemini-key').value.trim(),
        GEMINI_MODEL: document.getElementById('set-gemini-model').value.trim(),
        NOTIFICATIONS_ENABLED: document.getElementById('set-notifications').checked ? 'true' : 'false'
    };
    
    const btn = document.querySelector('.save-btn');
    const originalText = btn.innerHTML;
    btn.innerHTML = '<span class="spinner" style="display:inline-block; border-color:white; border-top-color:transparent; width:14px; height:14px; margin-right:8px;"></span> Salvando...';
    btn.disabled = true;

    try {
        const response = await fetch('/api/settings', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(payload)
        });
        const result = await response.json();
        
        if (result.status === 'success') {
            btn.innerHTML = '✅ Salvo com sucesso!';
            setTimeout(() => { btn.innerHTML = originalText; btn.disabled = false; }, 2000);
        } else {
            alert('Erro ao salvar as configurações.');
            btn.innerHTML = originalText; 
            btn.disabled = false;
        }
    } catch(e) {
        console.error("Erro ao salvar configs", e);
        alert('Erro de conexão ao salvar.');
        btn.innerHTML = originalText;
        btn.disabled = false;
    }
}

// FAB Logic
window.toggleFab = function() {
    const fabMenu = document.getElementById('fab-menu');
    const fabMain = document.getElementById('fab-main');
    
    if (fabMenu.classList.contains('hidden')) {
        fabMenu.classList.remove('hidden');
        fabMain.classList.add('active');
    } else {
        fabMenu.classList.add('hidden');
        fabMain.classList.remove('active');
    }
}

window.manualAdd = async function(type) {
    toggleFab(); // close menu
    
    try {
        if (type === 'glucose') {
            const val = prompt('Digite o valor da glicose (mg/dL):');
            if (!val) return;
            await fetch('/api/calibrate', {
                method: 'POST',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify({ value: val })
            });
            alert('Glicose registrada!');
            fetchDashboard();
        } else if (type === 'meal') {
            const carbs = prompt('Digite a quantidade de carboidratos (g):');
            if (!carbs) return;
            const desc = prompt('Opcional: O que você comeu?');
            await fetch('/api/manual/meal', {
                method: 'POST',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify({ carbs, description: desc })
            });
            alert('Refeição registrada!');
            fetchDashboard();
        } else if (type === 'insulin') {
            const typeInput = prompt('Qual o tipo de insulina? (R - Rápida, B - Basal)', 'R');
            if (!typeInput) return;
            const insulinType = typeInput.toUpperCase().startsWith('B') ? 'Basal' : 'Rápida';
            
            const units = prompt(`Digite a quantidade de insulina ${insulinType} (U):`);
            if (!units) return;
            
            await fetch('/api/manual/insulin', {
                method: 'POST',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify({ units, type: insulinType })
            });
            alert(`Insulina ${insulinType} registrada!`);
            fetchDashboard();
        } else if (type === 'context') {
            const contextType = prompt('Qual o contexto? (ex: Exercício, Estresse, Doente, Bebida)');
            if (!contextType) return;
            const desc = prompt('Mais algum detalhe?');
            await fetch('/api/events', {
                method: 'POST',
                headers: {'Content-Type': 'application/json'},
                body: JSON.stringify({ insight_id: 0, answer: contextType, description: desc })
            });
            alert('Contexto registrado!');
            fetchDashboard();
        }
    } catch(e) {
        console.error("Erro no registro manual", e);
        alert("Erro ao salvar.");
    }
}

window.toggleError = async function(id, isError) {
    try {
        const response = await fetch(`/api/readings/${id}/error`, {
            method: 'PATCH',
            headers: {'Content-Type': 'application/json'},
            body: JSON.stringify({ is_error: isError })
        });
        if (response.ok) {
            // Recarrega tudo para atualizar métricas e gráfico
            await Promise.all([fetchDashboard(), fetchChartData()]);
        } else {
            alert('Erro ao marcar leitura.');
        }
    } catch(e) {
        console.error("Failed to toggle error", e);
    }
}
