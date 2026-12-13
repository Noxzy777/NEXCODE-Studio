const OWNER = 'Noxzy777';
const REPO = 'NEXCODE-Studio';
const API = `https://api.github.com/repos/${OWNER}/${REPO}`;
const REPO_URL = `https://github.com/${OWNER}/${REPO}`;
const RELEASES_URL = `${REPO_URL}/releases`;
const $ = (selector, root = document) => root.querySelector(selector);
function make(tag, className, text) {
const node = document.createElement(tag);
if (className) node.className = className;
if (text !== undefined) node.textContent = text;
return node;
}
function currentCopy(translations, lang) { return translations[lang === 'en' ? 'en' : 'pt']; }
async function getJson(url) {
const response = await fetch(url, {
headers: { Accept: 'application/vnd.github+json' },
cache: 'no-cache',
credentials: 'omit',
referrerPolicy: 'strict-origin-when-cross-origin'
});
if (!response.ok) {
const error = new Error(`GitHub API returned ${response.status}`);
error.status = response.status;
throw error;
}
return response.json();
}
function formatDate(value, lang) {
if (!value) return '—';
const date = new Date(value);
if (Number.isNaN(date.getTime())) return '—';
return new Intl.DateTimeFormat(lang === 'en' ? 'en-US' : 'pt-BR', { day: '2-digit', month: 'short', year: 'numeric' }).format(date);
}
function renderLatestRelease(release, copy, lang) {
const container = $('#latest-release');
if (!container || !release) return;
const version = make('div', 'release-version', release.tag_name || release.name || 'Release');
const info = make('div', 'release-info');
const heading = make('h3', '', release.name || `${REPO} ${release.tag_name || ''}`.trim());
const body = make('p', '', release.body?.trim() || (lang === 'en' ? 'No release notes were supplied. Open the release page for details.' : 'Esta release não possui notas publicadas. Abra a página da versão para ver os detalhes.'));
const meta = make('div', 'release-meta');
meta.append(make('span', '', `${release.prerelease ? (lang === 'en' ? 'PRE-RELEASE' : 'PRÉ-RELEASE') : (lang === 'en' ? 'PUBLISHED' : 'PUBLICADA')} · ${formatDate(release.published_at, lang)}`));
meta.append(make('span', '', 'GITHUB / RELEASES'));
info.append(heading, body, meta);
const open = make('a', 'release-open', '↗');
open.href = release.html_url || RELEASES_URL;
open.target = '_blank';
open.rel = 'noopener noreferrer';
open.setAttribute('aria-label', copy.releaseOpen);
container.replaceChildren(version, info, open);
const assets = Array.isArray(release.assets) ? release.assets : [];
if (assets.length) {
const links = make('div', 'release-list');
const header = make('div', 'release-list-heading');
header.append(make('span', '', copy.releaseAssets), make('span', '', String(assets.length)));
links.append(header);
assets.slice(0, 4).forEach(asset => {
const row = make('div', 'release-list-item');
const details = make('div');
const title = make('strong', '', asset.name || (lang === 'en' ? 'Download asset' : 'Arquivo para download'));
const note = make('small', '', `${asset.size ? `${(asset.size / 1048576).toFixed(1)} MB` : ''}${/debug/i.test(asset.name || '') ? ` · ${copy.releaseDebug}` : ''}`);
details.append(title, note);
const link = make('a', '', copy.releaseDownload);
link.href = asset.browser_download_url || release.html_url || RELEASES_URL;
link.target = '_blank';
link.rel = 'noopener noreferrer';
link.setAttribute('download', '');
row.append(details, link);
links.append(row);
});
container.closest('.release-main')?.append(links);
}
}
function renderReleaseHistory(releases, copy, lang) {
const main = $('.release-main');
if (!main || !Array.isArray(releases) || releases.length < 2) return;
main.querySelector('.release-list-history')?.remove();
const history = make('div', 'release-list release-list-history');
const heading = make('div', 'release-list-heading');
heading.append(make('span', '', copy.releaseListTitle), make('span', '', `${Math.min(4, releases.length - 1)} / ${releases.length - 1}`));
history.append(heading);
releases.slice(1, 5).forEach(release => {
const row = make('div', 'release-list-item');
const text = make('div');
text.append(make('strong', '', release.name || release.tag_name || 'Release'));
text.append(make('small', '', `${release.tag_name || ''} · ${formatDate(release.published_at, lang)}`));
const link = make('a', '', '↗');
link.href = release.html_url || RELEASES_URL;
link.target = '_blank';
link.rel = 'noopener noreferrer';
link.setAttribute('aria-label', `${copy.releaseOpen}: ${release.tag_name || release.name || 'release'}`);
row.append(text, link);
history.append(row);
});
main.append(history);
}
function updateStatus(message, type = 'ok') {
const status = $('#github-status');
if (!status) return;
status.classList.toggle('is-error', type === 'error');
status.classList.toggle('is-success', type === 'ok');
const ring = make('span', 'status-ring');
ring.setAttribute('aria-hidden', 'true');
status.replaceChildren(ring, document.createTextNode(message));
}
export async function loadGithubData({ translations, getLanguage }) {
const lang = getLanguage();
const copy = currentCopy(translations, lang);
try {
const [repoResult, releasesResult] = await Promise.allSettled([
getJson(API),
getJson(`${API}/releases?per_page=6`)
]);
if (repoResult.status === 'fulfilled') {
const repo = repoResult.value;
$('#repo-stars')?.replaceChildren(document.createTextNode(Number(repo.stargazers_count || 0).toLocaleString(lang === 'en' ? 'en-US' : 'pt-BR')));
$('#repo-forks')?.replaceChildren(document.createTextNode(Number(repo.forks_count || 0).toLocaleString(lang === 'en' ? 'en-US' : 'pt-BR')));
$('#repo-updated')?.replaceChildren(document.createTextNode(formatDate(repo.pushed_at || repo.updated_at, lang)));
}
if (releasesResult.status === 'fulfilled') {
const releases = releasesResult.value.filter(item => !item.draft);
const latest = releases.find(item => !item.prerelease) || releases[0];
if (latest) renderLatestRelease(latest, copy, lang);
renderReleaseHistory(releases, copy, lang);
}
if (repoResult.status === 'rejected' && releasesResult.status === 'rejected') {
const limited = repoResult.reason?.status === 403 || repoResult.reason?.status === 429 || releasesResult.reason?.status === 403 || releasesResult.reason?.status === 429;
updateStatus(limited ? copy.apiRateLimit : copy.apiFallback, 'error');
} else {
updateStatus(copy.apiLive, 'ok');
}
} catch (error) {
console.warn('NEXCODE GitHub information could not be loaded:', error);
updateStatus(copy.apiFallback, 'error');
}
}