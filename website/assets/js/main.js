import { translations } from './translations.js';
import { loadGithubData } from './github.js';
const $ = (selector, root = document) => root.querySelector(selector);
const $$ = (selector, root = document) => [...root.querySelectorAll(selector)];
const languageToggle = $('#language-toggle');
const menuToggle = $('#menu-toggle');
const nav = $('#primary-nav');
let currentLanguage = 'pt';
function applyLanguage(language, persist = true) {
currentLanguage = language === 'en' ? 'en' : 'pt';
const dictionary = translations[currentLanguage];
document.documentElement.lang = currentLanguage === 'pt' ? 'pt-BR' : 'en';
$$('[data-i18n]').forEach((element) => {
const key = element.getAttribute('data-i18n');
const value = dictionary[key];
if (typeof value === 'string') element.innerHTML = value;
});
$$('[data-i18n-aria-label]').forEach((element) => {
const value = dictionary[element.getAttribute('data-i18n-aria-label')];
if (typeof value === 'string') element.setAttribute('aria-label', value);
});
if (languageToggle) {
languageToggle.textContent = currentLanguage === 'pt' ? 'EN' : 'PT';
languageToggle.setAttribute('aria-label', currentLanguage === 'pt' ? 'Switch language to English' : 'Mudar idioma para português');
languageToggle.setAttribute('aria-pressed', String(currentLanguage === 'en'));
}
const title = currentLanguage === 'pt'
? 'NEXCODE Studio — Seu espaço de código. No Android.'
: 'NEXCODE Studio — Your coding space. On Android.';
document.title = title;
const description = currentLanguage === 'pt'
? 'NEXCODE Studio — projeto de IDE Android-first desenvolvido pela X4R. Explore o produto, demonstração e versões oficiais.'
: 'NEXCODE Studio — an Android-first IDE project by X4R. Explore the product, demo and official releases.';
$('meta[name="description"]')?.setAttribute('content', description);
$('meta[property="og:title"]')?.setAttribute('content', title);
$('meta[property="og:description"]')?.setAttribute('content', description);
if (persist) {
try { localStorage.setItem('nexcode-site-language', currentLanguage); } catch { /* Storage may be unavailable. */ }
}
window.dispatchEvent(new CustomEvent('nexcode:languagechange', { detail: { language: currentLanguage } }));
}
function initLanguage() {
let stored = 'pt';
try { stored = localStorage.getItem('nexcode-site-language') || 'pt'; } catch { /* Use Portuguese by default. */ }
applyLanguage(stored, false);
languageToggle?.addEventListener('click', () => applyLanguage(currentLanguage === 'pt' ? 'en' : 'pt'));
}
function initMenu() {
if (!menuToggle || !nav) return;
const closeMenu = () => {
nav.classList.remove('is-open');
menuToggle.setAttribute('aria-expanded', 'false');
};
menuToggle.addEventListener('click', () => {
const willOpen = menuToggle.getAttribute('aria-expanded') !== 'true';
nav.classList.toggle('is-open', willOpen);
menuToggle.setAttribute('aria-expanded', String(willOpen));
});
$$('a', nav).forEach(link => link.addEventListener('click', closeMenu));
document.addEventListener('keydown', event => { if (event.key === 'Escape') closeMenu(); });
document.addEventListener('click', event => {
if (!nav.contains(event.target) && !menuToggle.contains(event.target)) closeMenu();
});
}
function initDemoTabs() {
const tabs = $$('[data-demo-tab]');
if (!tabs.length) return;
const workspace = $('.demo-workspace-view');
const code = $('.demo-code-view');
const agent = $('.demo-agent-view');
const heading = $('.demo-stage-header');
const content = { workspace, editor: code, agent };
const titles = {
pt: {
workspace: ['WORKSPACE / PROJECT TREE', 'O projeto, organizado.'],
editor: ['EDITOR / SOURCE VIEW', 'Código com contexto.'],
agent: ['AGENT / DEVELOPMENT TRACK', 'Um agente sob supervisão.']
},
en: {
workspace: ['WORKSPACE / PROJECT TREE', 'The project, in context.'],
editor: ['EDITOR / SOURCE VIEW', 'Code with context.'],
agent: ['AGENT / DEVELOPMENT TRACK', 'An agent with oversight.']
}
};
const update = key => {
tabs.forEach(tab => {
const selected = tab.dataset.demoTab === key;
tab.classList.toggle('is-active', selected);
tab.setAttribute('aria-selected', String(selected));
tab.tabIndex = selected ? 0 : -1;
});
Object.entries(content).forEach(([name, element]) => { if (element) element.hidden = name !== key; });
const language = currentLanguage === 'en' ? 'en' : 'pt';
const [overline, title] = titles[language][key];
const overlineNode = $('.demo-stage-overline', heading);
const titleNode = $('h3', heading);
if (overlineNode) overlineNode.textContent = overline;
if (titleNode) titleNode.textContent = title;
const badge = $('.demo-stage-badge', heading);
if (badge) badge.textContent = translations[language].demoIllustrative;
};
tabs.forEach((tab, index) => {
tab.addEventListener('click', () => update(tab.dataset.demoTab));
tab.addEventListener('keydown', event => {
if (event.key !== 'ArrowRight' && event.key !== 'ArrowLeft') return;
event.preventDefault();
const direction = event.key === 'ArrowRight' ? 1 : -1;
const next = tabs[(index + direction + tabs.length) % tabs.length];
next.focus();
update(next.dataset.demoTab);
});
});
window.addEventListener('nexcode:languagechange', () => {
const active = tabs.find(tab => tab.classList.contains('is-active'))?.dataset.demoTab || 'workspace';
update(active);
});
update('workspace');
}
function initScrollNavigation() {
if (!('IntersectionObserver' in window)) return;
const links = $$('[href^="#"]', nav || document).filter(link => link.getAttribute('href').length > 1);
const targets = links.map(link => $(link.getAttribute('href'))).filter(Boolean);
if (!targets.length) return;
const observer = new IntersectionObserver(entries => {
entries.forEach(entry => {
if (!entry.isIntersecting) return;
links.forEach(link => {
if (link.getAttribute('href') === `#${entry.target.id}`) link.setAttribute('aria-current', 'location');
else link.removeAttribute('aria-current');
});
});
}, { rootMargin: '-28% 0px -62% 0px', threshold: 0 });
targets.forEach(target => observer.observe(target));
}
$('#year')?.replaceChildren(document.createTextNode(String(new Date().getFullYear())));
initLanguage();
initMenu();
initDemoTabs();
initScrollNavigation();
loadGithubData({ translations, getLanguage: () => currentLanguage }).catch(() => {
const status = $('#github-status');
if (status) status.textContent = currentLanguage === 'pt'
? 'Não foi possível consultar o GitHub agora. Os links oficiais continuam disponíveis.'
: 'GitHub could not be reached right now. Official links are still available.';
});