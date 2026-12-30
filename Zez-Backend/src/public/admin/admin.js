    const API_BASE = '/api/admin';
    let currentToken = null;
    try { localStorage.removeItem('zez_admin_token'); } catch {}
    let cachedDevices = [];
    let cachedGlobalCalls = [];
    let cachedDeviceCalls = [];
    let currentActiveDeviceId = null;

    let selectedDeviceIds = new Set();
    let selectedGlobalCallIds = new Set();
    let selectedDeviceCallIds = new Set();

    // Global Chat Monitor State (hoisted to avoid TDZ ReferenceError)
    var cachedAdminChats = [];
    var selectedAdminConvId = null;
    var cachedDeviceRoster = null;
    var currentChatTargetDevice = null;
    var currentChatTargetUser = null;

    // Adaptive View Mode (Cards vs Table)
    let currentDevicesViewMode = localStorage.getItem('admin_devices_view_mode') || (window.innerWidth <= 768 ? 'cards' : 'table');
    let currentCallsViewMode = localStorage.getItem('admin_calls_view_mode') || (window.innerWidth <= 768 ? 'cards' : 'table');

    function setDevicesViewMode(mode) {
      currentDevicesViewMode = mode;
      localStorage.setItem('admin_devices_view_mode', mode);
      const isCards = mode === 'cards';
      document.getElementById('btnDevModeCards')?.classList.toggle('active', isCards);
      document.getElementById('btnDevModeTable')?.classList.toggle('active', !isCards);
      const cardsCont = document.getElementById('devicesCardsContainer');
      const tableCont = document.getElementById('devicesTableContainer');
      const hint = document.getElementById('devicesTableScrollHint');
      if (cardsCont) cardsCont.style.display = isCards ? 'grid' : 'none';
      if (tableCont) tableCont.style.display = isCards ? 'none' : 'block';
      if (hint) hint.style.display = isCards ? 'none' : (window.innerWidth <= 820 ? 'flex' : 'none');
    }

    function setCallsViewMode(mode) {
      currentCallsViewMode = mode;
      localStorage.setItem('admin_calls_view_mode', mode);
      const isCards = mode === 'cards';
      document.getElementById('btnCallModeCards')?.classList.toggle('active', isCards);
      document.getElementById('btnCallModeTable')?.classList.toggle('active', !isCards);
      const cardsCont = document.getElementById('callsCardsContainer');
      const tableCont = document.getElementById('callsTableContainer');
      const hint = document.getElementById('callsTableScrollHint');
      if (cardsCont) cardsCont.style.display = isCards ? 'grid' : 'none';
      if (tableCont) tableCont.style.display = isCards ? 'none' : 'block';
      if (hint) hint.style.display = isCards ? 'none' : (window.innerWidth <= 820 ? 'flex' : 'none');
    }

    // Theme setup
    let currentTheme = localStorage.getItem('zez_theme') || 'dark';
    function applyTheme(t) {
      document.documentElement.setAttribute('data-theme', t);
      currentTheme = t;
      localStorage.setItem('zez_theme', t);
      document.getElementById('themeSun').style.display = t === 'dark' ? 'block' : 'none';
      document.getElementById('themeMoon').style.display = t === 'dark' ? 'none' : 'block';
      if (cachedGlobalCalls.length > 0) renderTelemetryChart(cachedGlobalCalls);
    }
    applyTheme(currentTheme);

    document.getElementById('themeToggleBtn').addEventListener('click', () => {
      applyTheme(currentTheme === 'dark' ? 'light' : 'dark');
    });

    function showToast(msg) {
      const toast = document.getElementById('toast');
      toast.textContent = msg;
      toast.style.display = 'block';
      setTimeout(() => { toast.style.display = 'none'; }, 3000);
    }

    async function apiRequest(endpoint, options = {}) {
      const headers = { 'Content-Type': 'application/json', ...options.headers };
      if (currentToken) headers['Authorization'] = `Bearer ${currentToken}`;

      let res;
      try {
        res = await fetch(`${API_BASE}${endpoint}`, { ...options, headers, credentials: 'same-origin' });
      } catch (netErr) {
        throw new Error('Network error: Unable to reach server. Please check your connection.');
      }

      if (res.status === 401) {
        handleLogout();
        throw new Error('Session expired. Please log in again.');
      }

      let data;
      try {
        data = await res.json();
      } catch {
        throw new Error(`Server returned unexpected response (HTTP ${res.status})`);
      }

      if (!res.ok || data.success === false) {
        let msg = `Request failed (HTTP ${res.status})`;
        if (typeof data.error === 'string') {
          msg = data.error;
        } else if (data.error && typeof data.error === 'object') {
          msg = data.error.message || data.error.code || JSON.stringify(data.error);
        } else if (typeof data.message === 'string') {
          msg = data.message;
        }
        throw new Error(msg);
      }
      return data;
    }

    // Auth
    const loginForm = document.getElementById('loginForm');
    const authAlert = document.getElementById('authAlert');
    const authOverlay = document.getElementById('authOverlay');
    const appContainer = document.getElementById('appContainer');

    const btnTogglePassword = document.getElementById('btnTogglePassword');
    if (btnTogglePassword) {
      btnTogglePassword.addEventListener('click', () => {
        const passwordInput = document.getElementById('password');
        const showIcon = document.getElementById('eyeIconShow');
        const hideIcon = document.getElementById('eyeIconHide');
        if (passwordInput.type === 'password') {
          passwordInput.type = 'text';
          if (showIcon) showIcon.style.display = 'none';
          if (hideIcon) hideIcon.style.display = 'block';
        } else {
          passwordInput.type = 'password';
          if (showIcon) showIcon.style.display = 'block';
          if (hideIcon) hideIcon.style.display = 'none';
        }
      });
    }

    loginForm.addEventListener('submit', async (e) => {
      e.preventDefault();
      authAlert.style.display = 'none';

      const username = document.getElementById('username').value.trim();
      const password = document.getElementById('password').value;

      try {
        const data = await apiRequest('/login', {
          method: 'POST',
          body: JSON.stringify({ username, password })
        });

        currentToken = null;
        localStorage.setItem('zez_admin_user', data.username);

        showDashboard(data.username);
        showToast('Authenticated');
      } catch (err) {
        authAlert.textContent = err.message;
        authAlert.style.display = 'block';
      }
    });

    document.getElementById('logoutBtn').addEventListener('click', handleLogout);

    function handleLogout(skipServer = false) {
      if (!skipServer) {
        fetch(`${API_BASE}/logout`, { method: 'POST', credentials: 'same-origin' }).catch(() => {});
      }
      currentToken = null;
      localStorage.removeItem('zez_admin_token');
      localStorage.removeItem('zez_admin_user');
      appContainer.style.display = 'none';
      authOverlay.style.display = 'flex';
      const pwEl = document.getElementById('password');
      if (pwEl) pwEl.value = '';
    }

    function showDashboard(username) {
      authOverlay.style.display = 'none';
      appContainer.style.display = 'flex';
      const u = username || 'admin';
      document.getElementById('adminUsernameDisplay').textContent = u;
      const drawerUser = document.getElementById('drawerUsernameDisplay');
      if (drawerUser) drawerUser.textContent = u;
      const avatarEl = document.querySelector('.drawer-user-avatar');
      if (avatarEl) avatarEl.textContent = u[0].toUpperCase();
      loadAllData();
      setDevicesViewMode(currentDevicesViewMode);
      setCallsViewMode(currentCallsViewMode);
    }

    // Navigation Tabs
    const tabDevicesBtn = document.getElementById('tabDevicesBtn');
    const tabAllCallsBtn = document.getElementById('tabAllCallsBtn');
    const tabChatsBtn = document.getElementById('tabChatsBtn');
    const tabLocationBtn = document.getElementById('tabLocationBtn');
    const tabSettingsBtn = document.getElementById('tabSettingsBtn');
    const tabReleasesBtn = document.getElementById('tabReleasesBtn');
    const tabSystemBtn = document.getElementById('tabSystemBtn');
    const sectionDevices = document.getElementById('sectionDevices');
    const sectionAllCalls = document.getElementById('sectionAllCalls');
    const sectionChats = document.getElementById('sectionChats');
    const sectionLocation = document.getElementById('sectionLocation');
    const sectionSettings = document.getElementById('sectionSettings');
    const sectionReleases = document.getElementById('sectionReleases');
    const sectionSystem = document.getElementById('sectionSystem');

    function setActiveTab(tab) {
      // Desktop top nav
      tabDevicesBtn.classList.toggle('active', tab === 'devices');
      tabAllCallsBtn.classList.toggle('active', tab === 'calls');
      tabChatsBtn.classList.toggle('active', tab === 'chats');
      tabLocationBtn?.classList.toggle('active', tab === 'location');
      tabSettingsBtn.classList.toggle('active', tab === 'settings');
      tabReleasesBtn.classList.toggle('active', tab === 'releases');
      tabSystemBtn.classList.toggle('active', tab === 'system');

      // Mobile Drawer nav
      document.getElementById('drawerTabDevices')?.classList.toggle('active', tab === 'devices');
      document.getElementById('drawerTabCalls')?.classList.toggle('active', tab === 'calls');
      document.getElementById('drawerTabChats')?.classList.toggle('active', tab === 'chats');
      document.getElementById('drawerTabLocation')?.classList.toggle('active', tab === 'location');
      document.getElementById('drawerTabSettings')?.classList.toggle('active', tab === 'settings');
      document.getElementById('drawerTabReleases')?.classList.toggle('active', tab === 'releases');
      document.getElementById('drawerTabSystem')?.classList.toggle('active', tab === 'system');

      // Mobile Bottom nav
      document.getElementById('bnavDevices')?.classList.toggle('active', tab === 'devices');
      document.getElementById('bnavCalls')?.classList.toggle('active', tab === 'calls');
      document.getElementById('bnavChats')?.classList.toggle('active', tab === 'chats');
      document.getElementById('bnavReleases')?.classList.toggle('active', tab === 'releases');
      document.getElementById('bnavMore')?.classList.toggle('active', tab === 'settings' || tab === 'system' || tab === 'location');

      sectionDevices.style.display = tab === 'devices' ? 'block' : 'none';
      sectionAllCalls.style.display = tab === 'calls' ? 'block' : 'none';
      sectionChats.style.display = tab === 'chats' ? 'block' : 'none';
      if (sectionLocation) sectionLocation.style.display = tab === 'location' ? 'block' : 'none';
      sectionSettings.style.display = tab === 'settings' ? 'block' : 'none';
      sectionReleases.style.display = tab === 'releases' ? 'block' : 'none';
      sectionSystem.style.display = tab === 'system' ? 'block' : 'none';

      const heroSection = document.getElementById('heroSection');
      if (heroSection) {
        heroSection.style.display = (tab === 'devices' || tab === 'calls') ? 'grid' : 'none';
      }
      const telemetrySubtitle = document.getElementById('telemetrySubtitle');
      if (telemetrySubtitle) {
        telemetrySubtitle.textContent = tab === 'devices'
          ? 'Device registration and activity density'
          : 'Call sync density over time';
      }
    }

    // Mobile Drawer Controls
    function openMobileDrawer() {
      document.getElementById('mobileNavDrawer')?.classList.add('active');
      document.getElementById('mobileDrawerOverlay')?.classList.add('active');
      document.body.style.overflow = 'hidden';
    }

    function closeMobileDrawer() {
      document.getElementById('mobileNavDrawer')?.classList.remove('active');
      document.getElementById('mobileDrawerOverlay')?.classList.remove('active');
      document.body.style.overflow = '';
    }

    document.getElementById('btnMobileMenuToggle')?.addEventListener('click', openMobileDrawer);
    document.getElementById('btnCloseMobileDrawer')?.addEventListener('click', closeMobileDrawer);
    document.getElementById('mobileDrawerOverlay')?.addEventListener('click', closeMobileDrawer);
    document.getElementById('drawerBtnLogout')?.addEventListener('click', () => {
      closeMobileDrawer();
      handleLogout();
    });

    // Top Header Tab Listeners
    tabDevicesBtn.addEventListener('click', () => {
      setActiveTab('devices');
      loadDevices();
    });

    tabAllCallsBtn.addEventListener('click', () => {
      setActiveTab('calls');
      loadGlobalCalls();
    });

    tabChatsBtn.addEventListener('click', async () => {
      setActiveTab('chats');
      await loadChatDevicesRoster();
      await loadAdminChats();
    });

    tabLocationBtn?.addEventListener('click', () => {
      setActiveTab('location');
      loadLocationTimeline();
    });

    document.getElementById('drawerTabLocation')?.addEventListener('click', () => {
      closeMobileDrawer();
      setActiveTab('location');
      loadLocationTimeline();
    });

    tabSettingsBtn.addEventListener('click', () => {
      setActiveTab('settings');
      loadAdminUsers();
      loadBackendRoutes();
      const user = localStorage.getItem('zez_admin_user') || 'admin';
      document.getElementById('settingsCurrentUsernameInput').value = user;
    });

    tabReleasesBtn.addEventListener('click', () => {
      setActiveTab('releases');
      loadReleases();
    });

    tabSystemBtn.addEventListener('click', () => {
      setActiveTab('system');
      loadSystemDashboard();
      loadSystemFiles();
      loadB2StatsAndFiles();
    });

    // Mobile Drawer Item Listeners
    document.getElementById('drawerTabDevices')?.addEventListener('click', () => {
      closeMobileDrawer();
      setActiveTab('devices');
      loadDevices();
    });
    document.getElementById('drawerTabCalls')?.addEventListener('click', () => {
      closeMobileDrawer();
      setActiveTab('calls');
      loadGlobalCalls();
    });
    document.getElementById('drawerTabChats')?.addEventListener('click', async () => {
      closeMobileDrawer();
      setActiveTab('chats');
      await loadChatDevicesRoster();
      await loadAdminChats();
    });
    document.getElementById('drawerTabSettings')?.addEventListener('click', () => {
      closeMobileDrawer();
      setActiveTab('settings');
      loadAdminUsers();
      loadBackendRoutes();
      const user = localStorage.getItem('zez_admin_user') || 'admin';
      document.getElementById('settingsCurrentUsernameInput').value = user;
    });
    document.getElementById('drawerTabReleases')?.addEventListener('click', () => {
      closeMobileDrawer();
      setActiveTab('releases');
      loadReleases();
    });
    document.getElementById('drawerTabSystem')?.addEventListener('click', () => {
      closeMobileDrawer();
      setActiveTab('system');
      loadSystemDashboard();
      loadSystemFiles();
      loadB2StatsAndFiles();
    });

    // Mobile Bottom Navigation Bar Listeners
    document.getElementById('bnavDevices')?.addEventListener('click', () => {
      setActiveTab('devices');
      loadDevices();
      window.scrollTo({ top: 0, behavior: 'smooth' });
    });
    document.getElementById('bnavCalls')?.addEventListener('click', () => {
      setActiveTab('calls');
      loadGlobalCalls();
      window.scrollTo({ top: 0, behavior: 'smooth' });
    });
    document.getElementById('bnavChats')?.addEventListener('click', async () => {
      setActiveTab('chats');
      await loadChatDevicesRoster();
      await loadAdminChats();
      window.scrollTo({ top: 0, behavior: 'smooth' });
    });
    document.getElementById('bnavReleases')?.addEventListener('click', () => {
      setActiveTab('releases');
      loadReleases();
      window.scrollTo({ top: 0, behavior: 'smooth' });
    });
    document.getElementById('bnavMore')?.addEventListener('click', () => {
      openMobileDrawer();
    });

    // Refresh Handlers
    async function triggerFullRefresh(sourceName) {
      const icon = document.getElementById('globalRefreshIcon');
      if (icon) icon.style.transform = 'rotate(360deg)';
      try {
        await Promise.all([loadStats(), loadDevices(), loadAdminChatsBadge()]);
        if (tabAllCallsBtn.classList.contains('active')) {
          await loadGlobalCalls();
        } else {
          const { calls } = await apiRequest('/calls?limit=150');
          renderTelemetryChart(calls);
        }
        if (tabChatsBtn.classList.contains('active')) {
          await loadAdminChats();
        }
        if (tabSettingsBtn.classList.contains('active')) {
          await Promise.all([loadAdminUsers(), loadBackendRoutes()]);
        }
        if (tabSystemBtn.classList.contains('active')) {
          await Promise.all([loadSystemDashboard(), loadSystemFiles()]);
        }
        showToast(`${sourceName || 'Data'} refreshed`);
      } catch (err) {
        showToast('Refresh error: ' + err.message);
      } finally {
        setTimeout(() => { if (icon) icon.style.transform = 'none'; }, 500);
      }
    }

    document.getElementById('globalRefreshBtn')?.addEventListener('click', () => triggerFullRefresh('Telemetry'));
    document.getElementById('refreshBtn')?.addEventListener('click', () => triggerFullRefresh('Telemetry'));
    document.getElementById('btnRefreshDevices')?.addEventListener('click', () => {
      loadDevices();
      loadStats();
      showToast('Devices refreshed');
    });
    document.getElementById('btnRefreshCalls')?.addEventListener('click', () => {
      loadGlobalCalls();
      loadStats();
      showToast('Calls refreshed');
    });

    async function loadAllData() {
      try {
        await Promise.all([loadStats(), loadDevices(), loadAdminChatsBadge(), loadChatDevicesRoster()]);
        // Also load a slice of calls to draw the telemetry moment
        const { calls } = await apiRequest('/calls?limit=150');
        renderTelemetryChart(calls);
      } catch (err) {
        showToast(err.message);
      }
    }

    async function loadStats() {
      const { stats } = await apiRequest('/stats');
      document.getElementById('statTotalDevices').textContent = stats.total_devices ?? 0;
      document.getElementById('statActiveDevices').textContent = stats.active_devices_24h ?? 0;
      document.getElementById('statTotalCalls').textContent = stats.total_calls ?? 0;
      document.getElementById('statCallsToday').textContent = stats.calls_today ?? 0;

      // Ensure header navigation badges reflect live stats immediately on initial load
      const totalCalls = stats.total_calls ?? 0;
      const callsBadge = document.getElementById('callsBadge');
      if (callsBadge) callsBadge.textContent = totalCalls;
      const drawerCallsBadge = document.getElementById('drawerCallsBadge');
      if (drawerCallsBadge) drawerCallsBadge.textContent = totalCalls;

      const totalDevs = stats.total_devices ?? 0;
      const devicesBadge = document.getElementById('devicesBadge');
      if (devicesBadge) devicesBadge.textContent = totalDevs;
      const drawerDevBadge = document.getElementById('drawerDevicesBadge');
      if (drawerDevBadge) drawerDevBadge.textContent = totalDevs;
    }

    // Telemetry Chart Rendering (Quiet graphite grid, 1 accent moment)
    function renderTelemetryChart(calls) {
      const svg = document.getElementById('telemetrySvg');
      if (!calls || calls.length === 0) {
        svg.innerHTML = '<text x="350" y="65" text-anchor="middle" fill="currentColor" opacity="0.4" font-size="12">No telemetry data recorded</text>';
        return;
      }

      // Group calls by hour or day
      const buckets = new Array(24).fill(0);
      calls.forEach(c => {
        if (!c.callTimestamp) return;
        const h = new Date(c.callTimestamp).getHours();
        buckets[h]++;
      });

      const max = Math.max(...buckets, 1);
      const width = 700;
      const height = 130;
      const barWidth = 18;
      const gap = (width - (24 * barWidth)) / 25;

      let svgHtml = `
        <line x1="0" y1="30" x2="${width}" y2="30" stroke="currentColor" stroke-opacity="0.08" stroke-dasharray="2,2"/>
        <line x1="0" y1="70" x2="${width}" y2="70" stroke="currentColor" stroke-opacity="0.08" stroke-dasharray="2,2"/>
        <line x1="0" y1="110" x2="${width}" y2="110" stroke="currentColor" stroke-opacity="0.12"/>
      `;

      buckets.forEach((count, i) => {
        const x = gap + i * (barWidth + gap);
        const barHeight = Math.max((count / max) * 85, 3);
        const y = 110 - barHeight;
        const isPeak = count === max && max > 0;
        const color = isPeak ? 'var(--accent)' : 'currentColor';
        const opacity = isPeak ? '1' : (count > 0 ? '0.25' : '0.08');

        svgHtml += `
          <rect x="${x}" y="${y}" width="${barWidth}" height="${barHeight}" rx="2" fill="${color}" fill-opacity="${opacity}" />
          <text x="${x + barWidth/2}" y="125" text-anchor="middle" font-family="'JetBrains Mono', monospace" font-size="9" fill="currentColor" opacity="0.3">${i}</text>
        `;
      });

      svg.innerHTML = svgHtml;
    }

    function formatDeviceLabel(d) {
      if (!d) return 'Device';
      const base = d.device_name || d.device_model || d.model || d.androidid || d.hardware_id || 'Device';
      const custom = (d.custom_name || d.customName || '').trim();
      return custom ? `${base} (${custom})` : base;
    }

    window.renameDevice = async function(deviceId, currentCustomName, baseName) {
      const next = prompt(`Enter custom name for "${baseName || 'Device'}" (leave blank to clear):`, currentCustomName || '');
      if (next === null) return;
      try {
        await apiRequest(`/devices/${deviceId}/rename`, {
          method: 'PATCH',
          body: JSON.stringify({ customName: next.trim() })
        });
        showToast(next.trim() ? `Renamed to ${baseName} (${next.trim()})` : 'Custom device name cleared');
        await Promise.all([loadDevices(), loadChatDevicesRoster()]);
        if (document.getElementById('sectionLocation')?.style.display !== 'none') {
          loadLocationTimeline(false);
        }
      } catch (err) {
        showToast('Rename failed: ' + err.message);
      }
    };

    // Devices Management
    async function loadDevices() {
      const tbody = document.getElementById('devicesTableBody');
      try {
        const q = document.getElementById('deviceSearchInput').value.trim();
        const endpoint = q ? `/devices?q=${encodeURIComponent(q)}` : '/devices';
        const { devices } = await apiRequest(endpoint);
        cachedDevices = devices;
        document.getElementById('devicesBadge').textContent = devices.length;
        const drawerDevBadge = document.getElementById('drawerDevicesBadge');
        if (drawerDevBadge) drawerDevBadge.textContent = devices.length;

        const select = document.getElementById('filterCallDevice');
        const curVal = select.value;
        select.innerHTML = '<option value="ALL">All devices</option>' + devices.map(d => 
          `<option value="${d.id}">${escapeHtml(formatDeviceLabel(d))}</option>`
        ).join('');
        if (curVal && devices.some(d => d.id === curVal)) {
          select.value = curVal;
        } else {
          select.value = 'ALL';
        }

        selectedDeviceIds.clear();
        updateSelectedDevicesBar();

        if (devices.length === 0) {
          tbody.innerHTML = `<tr><td colspan="8" class="empty-state">No devices found</td></tr>`;
          renderDevicesCards([]);
          return;
        }

        tbody.innerHTML = devices.map(d => {
        const lastSeen = d.last_seen_at ? formatTimeAgo(new Date(d.last_seen_at)) : 'Never';
        const phone = d.primary_phone_number || d.sim1_phone_number || 'N/A';
        const carrier = d.sim1_carrier || d.sim2_carrier || 'None';
        const isOnline = d.is_online !== undefined ? d.is_online : (d.last_seen_at && (Date.now() - new Date(d.last_seen_at).getTime()) < 900000);
        const isStandby = d.is_standby !== undefined ? d.is_standby : false;
        const dotClass = isOnline ? 'online-pulse' : (isStandby ? 'standby' : 'offline');
        const dotTooltip = isOnline ? 'Online now (Connected)' : (isStandby ? 'Standby (Seen within 1h)' : 'Offline (Last seen: ' + lastSeen + ')');

        const quackyApp = d.apps_status?.quacky;
        const zezApp = d.apps_status?.zez;

        return `
          <tr>
            <td>
              <input type="checkbox" class="device-cb" data-id="${d.id}" data-change-action="toggle-device" data-id="${escapeHtml(d.id)}">
            </td>
            <td>
              <div style="display: flex; align-items: center; gap: 8px;">
                <span class="status-indicator-dot ${dotClass}" title="${dotTooltip}"></span>
                <div>
                  <div style="font-weight: 600;">${escapeHtml(formatDeviceLabel(d))}</div>
                  <div style="font-size: 11px; color: var(--text-muted);">${escapeHtml(d.manufacturer || '')} ${escapeHtml(d.brand || '')}</div>
                </div>
              </div>
            </td>
            <td>
              <div class="cell-mono" style="cursor: pointer;" data-action="copy-text" data-text="${escapeHtml(d.androidid || '')}" data-label="Hardware ID">
                ${escapeHtml(d.androidid || 'N/A')}
              </div>
            </td>
            <td>
              <div style="font-size: 12px; color: var(--text-secondary);">${escapeHtml(d.os_version ? 'Android ' + d.os_version : d.platform || 'Android')}</div>
              <div style="display: flex; gap: 5px; margin-top: 5px; flex-wrap: wrap;">
                <div class="app-track-badge ${quackyApp?.is_active ? 'glow-quacky' : (quackyApp?.installed ? 'inactive-app' : 'uninstalled-app')}"
                     data-action="show-app-details" data-id="${escapeHtml(d.id)}" data-app="quacky"
                     title="Quacky (${quackyApp?.is_active ? 'Online / Active' : (quackyApp?.installed ? 'Inactive' : 'Uninstalled')}) - Click for details">
                  <span class="app-badge-icon">Q</span>
                  <span>Quacky</span>
                  <span style="opacity: 0.85; font-size: 10px;">${escapeHtml(quackyApp?.version || 'v1.0.65')}</span>
                </div>
                <div class="app-track-badge ${zezApp?.is_active ? 'glow-zez' : (zezApp?.installed ? 'inactive-app' : 'uninstalled-app')}"
                     data-action="show-app-details" data-id="${escapeHtml(d.id)}" data-app="zez"
                     title="ZEZ (${zezApp?.is_active ? 'Online / Active' : (zezApp?.installed ? 'Inactive' : 'Uninstalled')}) - Click for details">
                  <span class="app-badge-icon">Z</span>
                  <span>ZEZ</span>
                  <span style="opacity: 0.85; font-size: 10px;">${escapeHtml(zezApp?.version || 'v1.0.6')}</span>
                </div>
              </div>
            </td>
            <td>
              <div>${escapeHtml(phone)}</div>
              <div style="font-size: 11px; color: var(--text-muted);">${escapeHtml(carrier)}</div>
            </td>
            <td>
              <span class="cell-mono" style="font-weight: 600;">${d.total_calls || 0}</span>
            </td>
            <td>
              <div>${lastSeen}</div>
            </td>
            <td style="text-align: right;">
              <div style="display: flex; gap: 6px; justify-content: flex-end;">
                <button class="btn btn-secondary btn-sm" data-action="rename-device" data-id="${escapeHtml(d.id)}" data-custom="${escapeHtml(d.custom_name || '')}" data-name="${escapeHtml(d.device_name || d.device_model || 'Device')}">Rename</button>
                <button class="btn btn-secondary btn-sm" data-action="open-device-meta" data-id="${escapeHtml(d.id)}">Metadata</button>
                <button class="btn btn-secondary btn-sm" data-action="open-device-calls" data-id="${escapeHtml(d.id)}">Calls</button>
                <button class="btn btn-secondary btn-sm" data-action="open-device-app-calls" data-id="${escapeHtml(d.id)}">App Calls</button>
                <button class="btn btn-secondary btn-sm" data-action="open-device-alarms" data-id="${escapeHtml(d.id)}">Alarms</button>
                <button class="btn btn-secondary btn-sm" data-action="open-device-notifs" data-id="${escapeHtml(d.id)}">Notifs</button>
                <button class="btn btn-secondary btn-sm" data-action="open-device-sms" data-id="${escapeHtml(d.id)}">SMS</button>
                <button class="btn btn-danger btn-sm" data-action="delete-device" data-id="${escapeHtml(d.id)}" data-name="${escapeHtml(d.device_name || d.device_model || 'Device')}">Delete</button>
              </div>
            </td>
          </tr>
        `;
      }).join('');

      renderDevicesCards(devices);
      // Ensure visibility is respected
      setDevicesViewMode(currentDevicesViewMode);
    } catch (err) {
      tbody.innerHTML = `<tr><td colspan="8" class="empty-state" style="color:var(--negative);">${escapeHtml(getErrorMessage(err, 'Failed to load registered devices'))}</td></tr>`;
      const devCards = document.getElementById('devicesCardsContainer');
      if (devCards) devCards.innerHTML = `<div style="padding: 24px; text-align: center; color: var(--negative); background: var(--surface-deep); border-radius: 8px;">${escapeHtml(getErrorMessage(err, 'Failed to load registered devices'))}</div>`;
    }
  }

  function renderDevicesCards(devices) {
    const container = document.getElementById('devicesCardsContainer');
    if (!container) return;
    if (!devices || devices.length === 0) {
      container.innerHTML = `
        <div style="padding: 32px 16px; text-align: center; color: var(--text-muted); background: var(--surface-deep); border-radius: 8px; border: 1px dashed var(--hairline);">
          <svg width="32" height="32" fill="none" stroke="currentColor" stroke-width="1.2" viewBox="0 0 24 24" style="margin: 0 auto 8px; display: block; opacity: 0.5;">
            <rect x="5" y="2" width="14" height="20" rx="2"/><path d="M12 18h.01"/>
          </svg>
          <div style="font-size: 14px; font-weight: 500; color: var(--text-primary); margin-bottom: 2px;">No registered devices found</div>
          <div style="font-size: 12px;">Install and launch the app on an Android device to register it.</div>
        </div>
      `;
      return;
    }

    container.innerHTML = devices.map(d => {
      const lastSeen = d.last_seen_at ? formatTimeAgo(new Date(d.last_seen_at)) : 'Never';
      const phone = d.primary_phone_number || d.sim1_phone_number || 'No phone';
      const carrier = d.sim1_carrier || d.sim2_carrier || 'No carrier';
      const isOnline = d.is_online !== undefined ? d.is_online : (d.last_seen_at && (Date.now() - new Date(d.last_seen_at).getTime()) < 900000);
      const isStandby = d.is_standby !== undefined ? d.is_standby : false;
      const dotClass = isOnline ? 'online-pulse' : (isStandby ? 'standby' : 'offline');
      const dotTooltip = isOnline ? 'Online now (Connected)' : (isStandby ? 'Standby (Seen within 1h)' : 'Offline (Last seen: ' + lastSeen + ')');

      const quackyApp = d.apps_status?.quacky;
      const zezApp = d.apps_status?.zez;

      return `
        <div class="device-card">
          <div class="device-card-header">
            <div style="display: flex; align-items: flex-start; gap: 10px; min-width: 0; flex: 1;">
              <input type="checkbox" class="device-cb" data-id="${d.id}" data-change-action="toggle-device" data-id="${escapeHtml(d.id)}" style="margin-top: 3px;">
              <div style="min-width: 0; flex: 1;">
                <div style="display: flex; align-items: center; gap: 7px;">
                  <span class="status-indicator-dot ${dotClass}" title="${dotTooltip}"></span>
                  <span class="device-card-title">${escapeHtml(formatDeviceLabel(d))}</span>
                </div>
                <div class="device-card-sub" style="margin-top: 2px;">${escapeHtml(d.manufacturer || '')} ${escapeHtml(d.brand || '')}</div>
              </div>
            </div>
            <div style="display: flex; gap: 5px; flex-direction: column; align-items: flex-end;">
              <div class="app-track-badge ${quackyApp?.is_active ? 'glow-quacky' : (quackyApp?.installed ? 'inactive-app' : 'uninstalled-app')}"
                   data-action="show-app-details" data-id="${escapeHtml(d.id)}" data-app="quacky"
                   title="Quacky (${quackyApp?.is_active ? 'Online / Active' : (quackyApp?.installed ? 'Inactive' : 'Uninstalled')}) - Click for details">
                <span class="app-badge-icon">Q</span>
                <span>Quacky</span>
                <span style="opacity: 0.85; font-size: 10px;">${escapeHtml(quackyApp?.version || 'v1.0.65')}</span>
              </div>
              <div class="app-track-badge ${zezApp?.is_active ? 'glow-zez' : (zezApp?.installed ? 'inactive-app' : 'uninstalled-app')}"
                   data-action="show-app-details" data-id="${escapeHtml(d.id)}" data-app="zez"
                   title="ZEZ (${zezApp?.is_active ? 'Online / Active' : (zezApp?.installed ? 'Inactive' : 'Uninstalled')}) - Click for details">
                <span class="app-badge-icon">Z</span>
                <span>ZEZ</span>
                <span style="opacity: 0.85; font-size: 10px;">${escapeHtml(zezApp?.version || 'v1.0.6')}</span>
              </div>
            </div>
          </div>

          <div class="device-card-grid">
            <div class="card-grid-cell">
              <span class="card-cell-label">Hardware ID</span>
              <span class="cell-mono card-cell-value" style="cursor: pointer;" data-action="copy-text" data-text="${escapeHtml(d.androidid || '')}" data-label="Hardware ID" title="Click to copy">${escapeHtml(d.androidid || 'N/A')}</span>
            </div>
            <div class="card-grid-cell">
              <span class="card-cell-label">OS Platform</span>
              <span class="card-cell-value">${escapeHtml(d.os_version ? 'Android ' + d.os_version : d.platform || 'Android')}</span>
            </div>
            <div class="card-grid-cell">
              <span class="card-cell-label">Phone &amp; Carrier</span>
              <span class="card-cell-value">${escapeHtml(phone)} • ${escapeHtml(carrier)}</span>
            </div>
            <div class="card-grid-cell">
              <span class="card-cell-label">Total Calls</span>
              <span class="cell-mono card-cell-value" style="font-weight: 700; color: var(--accent);">${d.total_calls || 0} calls</span>
            </div>
          </div>

          <div class="device-card-footer">
            <span style="font-size: 11px; color: var(--text-muted);">Seen: ${lastSeen}</span>
            <div class="device-card-actions">
              <button class="btn btn-secondary btn-sm" data-action="rename-device" data-id="${escapeHtml(d.id)}" data-custom="${escapeHtml(d.custom_name || '')}" data-name="${escapeHtml(d.device_name || d.device_model || 'Device')}">Rename</button>
              <button class="btn btn-secondary btn-sm" data-action="open-device-meta" data-id="${escapeHtml(d.id)}">Meta</button>
              <button class="btn btn-secondary btn-sm" data-action="open-device-calls" data-id="${escapeHtml(d.id)}">Calls</button>
              <button class="btn btn-secondary btn-sm" data-action="open-device-app-calls" data-id="${escapeHtml(d.id)}">App Calls</button>
              <button class="btn btn-secondary btn-sm" data-action="open-device-alarms" data-id="${escapeHtml(d.id)}">Alarms</button>
              <button class="btn btn-secondary btn-sm" data-action="open-device-notifs" data-id="${escapeHtml(d.id)}">Notifs</button>
              <button class="btn btn-secondary btn-sm" data-action="open-device-sms" data-id="${escapeHtml(d.id)}">SMS</button>
              <button class="btn btn-danger btn-sm" data-action="delete-device" data-id="${escapeHtml(d.id)}" data-name="${escapeHtml(d.device_name || d.device_model || 'Device')}">Delete</button>
            </div>
          </div>
        </div>
      `;
    }).join('');
  }

    document.getElementById('deviceSearchInput')?.addEventListener('input', debounce(loadDevices, 300));

    window.toggleDeviceSelection = function(id, isChecked) {
      if (isChecked) selectedDeviceIds.add(id);
      else selectedDeviceIds.delete(id);
      updateSelectedDevicesBar();
    };

    document.getElementById('selectAllDevices')?.addEventListener('change', (e) => {
      const checked = e.target.checked;
      document.querySelectorAll('.device-cb').forEach(cb => {
        cb.checked = checked;
        const id = cb.dataset.id;
        if (checked) selectedDeviceIds.add(id);
        else selectedDeviceIds.delete(id);
      });
      updateSelectedDevicesBar();
    });

    function updateSelectedDevicesBar() {
      const count = selectedDeviceIds.size;
      const btn = document.getElementById('btnDeleteSelectedDevices');
      if (document.getElementById('selectedDevicesCount')) {
        document.getElementById('selectedDevicesCount').textContent = count;
      }
      if (btn) btn.style.display = count > 0 ? 'inline-flex' : 'none';
    }

    document.getElementById('btnDeleteSelectedDevices')?.addEventListener('click', async () => {
      const count = selectedDeviceIds.size;
      if (!confirm(`Delete ${count} selected device(s) and records?`)) return;

      try {
        const res = await apiRequest('/devices/batch-delete', {
          method: 'POST',
          body: JSON.stringify({ deviceIds: Array.from(selectedDeviceIds) })
        });
        showToast(res.message);
        loadAllData();
      } catch (err) {
        showToast(err.message);
      }
    });

    window.deleteSingleDevice = async function(deviceId, name) {
      if (!confirm(`Delete device "${name}" and all records?`)) return;

      try {
        const res = await apiRequest(`/devices/${deviceId}`, { method: 'DELETE' });
        showToast(res.message);
        loadAllData();
      } catch (err) {
        showToast(err.message);
      }
    };

    function getDeviceSourceBadgeHtml(d, category) {
      if (!d) return '';
      const apps = d.apps_status || {};
      const hasQuacky = Boolean(apps.quacky?.installed || d.device_details?.apps?.quacky?.installed);
      const hasZez = Boolean(apps.zez?.installed || d.device_details?.apps?.zez?.installed);

      const pill = (label, isQuacky) => `
        <span style="display:inline-flex;align-items:center;gap:4px;padding:2px 8px;border-radius:999px;font-size:11px;font-weight:600;border:1px solid ${isQuacky ? 'rgba(56,189,248,0.45)' : 'rgba(16,185,129,0.45)'};background:${isQuacky ? 'rgba(56,189,248,0.14)' : 'rgba(16,185,129,0.14)'};color:${isQuacky ? '#38bdf8' : '#10b981'};">
          ${isQuacky ? 'Q · Quacky' : 'Z · ZEZ'}
        </span>`;

      // Calls, App Calls, Notifs are primarily gathered by ZEZ (unless only Quacky exists)
      if (category === 'calls' || category === 'app_calls' || category === 'notifs') {
        if (hasZez && hasQuacky) return pill('ZEZ', false) + ' <span style="font-size:11px;color:var(--text-muted);">Primary Source</span>';
        if (hasZez) return pill('ZEZ', false);
        if (hasQuacky) return pill('Quacky', true);
        return pill('ZEZ', false);
      }
      // Alarms & Metadata can come from ZEZ, Quacky, or Both
      if (hasZez && hasQuacky) {
        return pill('ZEZ', false) + ' ' + pill('Quacky', true) + ' <span style="font-size:11px;color:var(--text-muted);font-weight:600;">(Both)</span>';
      }
      if (hasZez) return pill('ZEZ', false);
      if (hasQuacky) return pill('Quacky', true);
      return '';
    }

    // Metadata Modal
    window.openDeviceMeta = function(deviceId) {
      const d = cachedDevices.find(item => item.id === deviceId);
      if (!d) return;

      document.getElementById('metaModalTitle').textContent = `Metadata: ${d.device_name || d.device_model || 'Device'}`;
      const srcEl = document.getElementById('metaSourceBadge');
      if (srcEl) srcEl.innerHTML = getDeviceSourceBadgeHtml(d, 'meta');
      const container = document.getElementById('metaGridContainer');

      container.innerHTML = `
        <div class="meta-cell"><div class="meta-key">Database ID</div><div class="meta-val cell-mono">${d.id}</div></div>
        <div class="meta-cell"><div class="meta-key">Hardware Android ID</div><div class="meta-val cell-mono">${d.androidid || 'N/A'}</div></div>
        <div class="meta-cell"><div class="meta-key">Persistent UUID</div><div class="meta-val cell-mono">${d.persistentid || 'N/A'}</div></div>
        <div class="meta-cell"><div class="meta-key">Device model</div><div class="meta-val">${escapeHtml(d.device_name || 'N/A')} (${escapeHtml(d.device_model || 'N/A')})</div></div>
        <div class="meta-cell"><div class="meta-key">Manufacturer</div><div class="meta-val">${escapeHtml(d.manufacturer || 'N/A')} / ${escapeHtml(d.brand || 'N/A')}</div></div>
        <div class="meta-cell"><div class="meta-key">OS & platform</div><div class="meta-val">${escapeHtml(d.platform || 'Android')} (${escapeHtml(d.os_version || 'N/A')})</div></div>
        <div class="meta-cell"><div class="meta-key">App version</div><div class="meta-val">v${escapeHtml(d.app_version || '1.0.0')}</div></div>
        <div class="meta-cell"><div class="meta-key">Primary phone</div><div class="meta-val">${escapeHtml(d.primary_phone_number || 'N/A')}</div></div>
        <div class="meta-cell"><div class="meta-key">SIM 1 carrier</div><div class="meta-val">${escapeHtml(d.sim1_carrier || 'N/A')} (${escapeHtml(d.sim1_country_iso || '')})</div></div>
        <div class="meta-cell"><div class="meta-key">SIM 2 carrier</div><div class="meta-val">${escapeHtml(d.sim2_carrier || 'N/A')} (${escapeHtml(d.sim2_country_iso || '')})</div></div>
        <div class="meta-cell"><div class="meta-key">Registration status</div><div class="meta-val">${escapeHtml(d.registration_status || 'active')}</div></div>
        <div class="meta-cell"><div class="meta-key">Last check-in</div><div class="meta-val">${d.last_seen_at ? new Date(d.last_seen_at).toLocaleString() : 'Never'}</div></div>
      `;

      document.getElementById('metaJsonBlock').textContent = JSON.stringify(d.device_details || {}, null, 2);
      document.getElementById('deviceMetaModal').style.display = 'flex';
    };

    window.closeMetaModal = function() {
      document.getElementById('deviceMetaModal').style.display = 'none';
    };

    window.showAppDetailsModal = function(deviceId, appKey) {
      const d = (cachedDevices || []).find(dev => String(dev.id) === String(deviceId));
      if (!d) return;
      const appInfo = d.apps_status?.[appKey] || null;
      const appName = appKey === 'quacky' ? 'Quacky' : 'ZEZ';
      const isQuacky = appKey === 'quacky';

      document.getElementById('appDetailsModalTitle').innerHTML = `
        <span style="display:inline-flex; align-items:center; gap:8px;">
          <span class="app-track-badge ${appInfo?.is_active ? (isQuacky ? 'glow-quacky' : 'glow-zez') : (appInfo?.installed ? 'inactive-app' : 'uninstalled-app')}" style="cursor:default;">
            <span class="app-badge-icon">${isQuacky ? 'Q' : 'Z'}</span>
            <span>${escapeHtml(appName)}</span>
          </span>
          <span>Application Telemetry & Status</span>
        </span>
      `;

      const lastSeenStr = appInfo?.last_seen ? new Date(appInfo.last_seen).toLocaleString() : 'Never';
      const statusText = appInfo?.is_active
        ? '<span style="color:#10b981; font-weight:600;">● Online / Active</span>'
        : (appInfo?.installed
          ? '<span style="color:var(--text-secondary); font-weight:500;">○ Inactive (Closed)</span>'
          : '<span style="color:var(--text-muted); font-weight:500;">✕ Uninstalled / Not detected</span>');

      const uninstallNote = (!appInfo?.installed || !appInfo?.last_seen)
        ? '<div style="margin-top:12px; padding:10px 14px; background:rgba(239,68,68,0.08); border:1px solid rgba(239,68,68,0.25); border-radius:6px; font-size:12px; color:#ef4444;">App uninstalled or inactive. Last heartbeat not detected within active window.</div>'
        : '';

      const content = `
        <div style="display:flex; flex-direction:column; gap:14px;">
          <div style="background:var(--surface-deep); border:1px solid var(--hairline); border-radius:8px; padding:14px;">
            <div style="font-size:11px; text-transform:uppercase; letter-spacing:0.5px; color:var(--text-muted); margin-bottom:8px; font-weight:600;">Device Context</div>
            <div style="display:grid; grid-template-columns:1fr 1fr; gap:10px; font-size:13px;">
              <div>Device: <strong style="color:var(--text-primary);">${escapeHtml(d.device_name || d.device_model || 'Unknown')}</strong></div>
              <div>OS: <strong style="color:var(--text-primary);">${escapeHtml(d.os_version ? 'Android ' + d.os_version : d.platform || 'Android')}</strong></div>
              <div>Hardware ID: <code style="font-family:'JetBrains Mono', monospace; font-size:11px;">${escapeHtml(d.androidid || 'N/A')}</code></div>
              <div>Overall Device: ${d.is_online ? '<span style="color:#10b981;">Online</span>' : (d.is_standby ? '<span style="color:#f59e0b;">Standby</span>' : '<span style="color:var(--text-muted);">Offline</span>')}</div>
            </div>
          </div>

          <div style="background:var(--surface-deep); border:1px solid var(--hairline); border-radius:8px; padding:14px;">
            <div style="font-size:11px; text-transform:uppercase; letter-spacing:0.5px; color:var(--text-muted); margin-bottom:8px; font-weight:600;">${escapeHtml(appName)} Release & Install Report</div>
            <div style="display:grid; grid-template-columns:1fr 1fr; gap:10px; font-size:13px;">
              <div>Application Status: ${statusText}</div>
              <div>Installed Version: <strong style="font-family:'JetBrains Mono', monospace; color:var(--accent);">${escapeHtml(appInfo?.version || d.app_version || 'N/A')}</strong></div>
              <div>Package Name: <code style="font-family:'JetBrains Mono', monospace; font-size:11px;">${escapeHtml(appInfo?.package || (isQuacky ? 'com.zez.app' : 'app.z.manager'))}</code></div>
              <div>Last Heartbeat: <strong style="color:var(--text-primary);">${escapeHtml(lastSeenStr)}</strong></div>
            </div>
            ${uninstallNote}
          </div>
        </div>
      `;

      document.getElementById('appDetailsModalContent').innerHTML = content;
      document.getElementById('appDetailsModal').style.display = 'flex';
    };

    window.closeAppDetailsModal = function() {
      document.getElementById('appDetailsModal').style.display = 'none';
    };

    // Device Specific Calls View Mode & Logic
    let currentDevCallsMode = 'cards';

    window.setDevCallsViewMode = function(mode) {
      currentDevCallsMode = mode;
      const isCards = mode === 'cards';
      document.getElementById('btnDevCallsCards')?.classList.toggle('active', isCards);
      document.getElementById('btnDevCallsTable')?.classList.toggle('active', !isCards);
      const cardsCont = document.getElementById('devCallsCardsContainer');
      const tableCont = document.getElementById('devCallsTableContainer');
      const hint = document.getElementById('devCallsTableScrollHint');
      if (cardsCont) cardsCont.style.display = isCards ? 'grid' : 'none';
      if (tableCont) tableCont.style.display = isCards ? 'none' : 'block';
      if (hint) hint.style.display = isCards ? 'none' : (window.innerWidth <= 820 ? 'flex' : 'none');
    };

    window.openDeviceCalls = async function(deviceId) {
      currentActiveDeviceId = deviceId;
      const d = cachedDevices.find(item => item.id === deviceId);

      document.getElementById('dcmName').textContent = d ? (d.device_name || d.device_model) : 'Device';
      document.getElementById('dcmAndroidId').textContent = d ? (d.androidid || 'N/A') : 'N/A';
      document.getElementById('dcmModel').textContent = d ? `${d.manufacturer || ''} ${d.device_model || ''}` : '-';
      document.getElementById('dcmTotalCalls').textContent = d ? (d.total_calls || 0) : '0';
      const badge = document.getElementById('dcmCallsBadge');
      if (badge) badge.textContent = d ? (d.total_calls || 0) : '0';
      const srcEl = document.getElementById('dcmSourceBadge');
      if (srcEl) srcEl.innerHTML = getDeviceSourceBadgeHtml(d, 'calls');

      selectedDeviceCallIds.clear();
      updateSelectedDevCallsBar();
      setDevCallsViewMode(currentDevCallsMode);

      document.getElementById('deviceCallsModal').style.display = 'flex';
      await loadDeviceSpecificCalls();
    };

    window.closeDeviceCallsModal = function() {
      document.getElementById('deviceCallsModal').style.display = 'none';
      currentActiveDeviceId = null;
    };

    let devCallsPage = 1;
    let devCallsHasMore = false;
    let devCallsLoading = false;

    async function loadDeviceSpecificCalls(append = false) {
      if (!currentActiveDeviceId) return;
      if (append && (devCallsLoading || !devCallsHasMore)) return;
      devCallsLoading = true;
      if (!append) {
        devCallsPage = 1;
        devCallsHasMore = false;
      }

      const tbody = document.getElementById('devCallsTableBody');
      const cardsContainer = document.getElementById('devCallsCardsContainer');
      if (!append) {
        tbody.innerHTML = `<tr><td colspan="8" class="empty-state">Loading call records...</td></tr>`;
        if (cardsContainer) {
          cardsContainer.innerHTML = `<div style="grid-column: 1 / -1; padding: 24px; text-align: center; color: var(--text-secondary);">Loading call records...</div>`;
        }
      }

      const q = document.getElementById('devCallSearchInput').value.trim();
      const type = document.getElementById('devCallTypeFilter').value;

      let url = `/devices/${currentActiveDeviceId}/calls?limit=35&page=${devCallsPage}`;
      if (q) url += `&q=${encodeURIComponent(q)}`;
      if (type && type !== 'ALL') url += `&type=${encodeURIComponent(type)}`;

      try {
        const res = await apiRequest(url);
        const chunk = res.calls || [];
        cachedDeviceCalls = append ? cachedDeviceCalls.concat(chunk) : chunk;
        const total = res.total !== undefined ? res.total : cachedDeviceCalls.length;
        devCallsHasMore = cachedDeviceCalls.length < total && chunk.length > 0;
        if (devCallsHasMore) devCallsPage += 1;
        const badge = document.getElementById('dcmCallsBadge');
        if (badge) badge.textContent = total;
        renderDeviceCallsTable(cachedDeviceCalls);
        renderDeviceCallsCards(cachedDeviceCalls);
      } catch (err) {
        if (!append) {
          const errorMsg = escapeHtml(getErrorMessage(err, 'Failed to load device call logs'));
          tbody.innerHTML = `<tr><td colspan="8" class="empty-state" style="color:var(--negative);">${errorMsg}</td></tr>`;
          if (cardsContainer) {
            cardsContainer.innerHTML = `<div style="grid-column: 1 / -1; padding: 24px; text-align: center; color: var(--negative);">${errorMsg}</div>`;
          }
        }
      } finally {
        devCallsLoading = false;
      }
    }

    function renderDeviceCallsTable(calls) {
      const tbody = document.getElementById('devCallsTableBody');
      selectedDeviceCallIds.clear();
      updateSelectedDevCallsBar();
      document.getElementById('selectAllDevCalls').checked = false;

      if (calls.length === 0) {
        tbody.innerHTML = `<tr><td colspan="8" class="empty-state">No call logs found</td></tr>`;
        return;
      }

      tbody.innerHTML = calls.map(c => {
        const d = c.call || {};
        const type = (d.type || 'UNKNOWN').toUpperCase();
        const badgeClass = getBadgeClass(type);
        const duration = formatDuration(d.duration || 0);
        const timestamp = c.callTimestamp ? new Date(c.callTimestamp).toLocaleString() : 'N/A';
        const encStatus = c.decryptionFailed 
          ? '<span style="color:var(--negative);">Cipher error</span>' 
          : '<span style="color:var(--positive);">Verified AES-256</span>';

        return `
          <tr>
            <td>
              <input type="checkbox" class="dev-call-cb" data-id="${c.id}" data-change-action="toggle-dev-call" data-id="${escapeHtml(c.id)}">
            </td>
            <td><span class="badge ${badgeClass}">${type.toLowerCase()}</span></td>
            <td style="font-weight: 500;">${escapeHtml(d.name || 'Unknown')}</td>
            <td class="cell-mono">${escapeHtml(d.phoneNumber || 'Private')}</td>
            <td class="cell-mono">${duration}</td>
            <td>${timestamp}</td>
            <td>${encStatus}</td>
            <td style="text-align: right;">
              <button class="btn btn-danger btn-sm" data-action="delete-call" data-id="${escapeHtml(c.id)}" data-device-scope="true">Delete</button>
            </td>
          </tr>
        `;
      }).join('');
    }

    function renderDeviceCallsCards(calls) {
      const container = document.getElementById('devCallsCardsContainer');
      if (!container) return;
      if (!calls || calls.length === 0) {
        container.innerHTML = `
          <div style="grid-column: 1 / -1; padding: 36px 16px; text-align: center; color: var(--text-secondary); background: var(--surface-deep); border-radius: 8px; border: 1px dashed var(--hairline);">
            <svg width="32" height="32" fill="none" stroke="currentColor" stroke-width="1.2" viewBox="0 0 24 24" style="margin: 0 auto 10px; opacity: 0.5; display: block;">
              <path d="M22 16.92v3a2 2 0 0 1-2.18 2 19.79 19.79 0 0 1-8.63-3.07 19.5 19.5 0 0 1-6-6 19.79 19.79 0 0 1-3.07-8.67A2 2 0 0 1 4.11 2h3a2 2 0 0 1 2 1.72 12.84 12.84 0 0 0 .7 2.81 2 2 0 0 1-.45 2.11L8.09 9.91a16 16 0 0 0 6 6l1.27-1.27a2 2 0 0 1 2.11-.45 12.84 12.84 0 0 0 2.81.7A2 2 0 0 1 22 16.92z"/>
            </svg>
            <div style="font-size: 14px; font-weight: 500; color: var(--text-primary); margin-bottom: 4px;">No call records found</div>
            <div style="font-size: 12px; color: var(--text-muted); max-width: 320px; margin: 0 auto;">No call records match the current filter on this device.</div>
          </div>
        `;
        return;
      }

      container.innerHTML = calls.map(c => {
        const d = c.call || {};
        const type = (d.type || 'UNKNOWN').toUpperCase();
        const badgeClass = getBadgeClass(type);
        const duration = formatDuration(d.duration || 0);
        const timestamp = c.callTimestamp ? new Date(c.callTimestamp).toLocaleString() : 'N/A';
        const encStatus = c.decryptionFailed 
          ? '<span style="color:var(--negative); font-size:10px;">Cipher error</span>' 
          : '<span style="color:var(--positive); font-size:10px;">Verified AES-256</span>';
        const isChecked = selectedDeviceCallIds.has(c.id);

        return `
          <div class="call-card" style="margin: 0;">
            <div class="call-card-top">
              <div class="call-card-contact-wrap">
                <input type="checkbox" class="dev-call-cb" data-id="${c.id}" ${isChecked ? 'checked' : ''} data-change-action="toggle-dev-call" data-id="${escapeHtml(c.id)}">
                <span class="badge ${badgeClass}" style="text-transform: capitalize; font-size: 10px; padding: 1px 6px;">${type.toLowerCase()}</span>
                <span class="call-card-contact" title="${escapeHtml(d.name || 'Unknown contact')}">${escapeHtml(d.name || 'Unknown contact')}</span>
              </div>
              <span class="call-card-duration">${duration}</span>
            </div>
            <div class="call-card-mid">
              <span class="call-card-phone" data-action="copy-text" data-text="${escapeHtml(d.phoneNumber || '')}" data-label="Phone number" title="Click to copy">${escapeHtml(d.phoneNumber || 'Private number')}</span>
              <span class="badge badge-neutral" style="font-size: 10px;">${escapeHtml(d.type || 'CALL')}</span>
            </div>
            <div class="call-card-bottom">
              <div>
                <span>${timestamp}</span>
                <span style="margin: 0 4px;">•</span>
                ${encStatus}
              </div>
              <button class="btn btn-danger btn-xs" data-action="delete-call" data-id="${escapeHtml(c.id)}" data-device-scope="true" style="padding: 2px 8px; font-size: 11px;">Delete</button>
            </div>
          </div>
        `;
      }).join('');
    }

    document.getElementById('devCallSearchInput')?.addEventListener('input', debounce(loadDeviceSpecificCalls, 300));
    document.getElementById('devCallTypeFilter')?.addEventListener('change', loadDeviceSpecificCalls);

    window.toggleDevCallSelection = function(id, isChecked) {
      if (isChecked) selectedDeviceCallIds.add(id);
      else selectedDeviceCallIds.delete(id);
      document.querySelectorAll(`.dev-call-cb[data-id="${id}"]`).forEach(cb => { cb.checked = isChecked; });
      updateSelectedDevCallsBar();
    };

    document.getElementById('selectAllDevCalls')?.addEventListener('change', (e) => {
      const checked = e.target.checked;
      document.querySelectorAll('.dev-call-cb').forEach(cb => {
        cb.checked = checked;
        const id = cb.dataset.id;
        if (id) {
          if (checked) selectedDeviceCallIds.add(id);
          else selectedDeviceCallIds.delete(id);
        }
      });
      updateSelectedDevCallsBar();
    });

    function updateSelectedDevCallsBar() {
      const count = selectedDeviceCallIds.size;
      const btn = document.getElementById('btnDeleteSelectedDevCalls');
      if (document.getElementById('selectedDevCallsCount')) {
        document.getElementById('selectedDevCallsCount').textContent = count;
      }
      if (btn) btn.style.display = count > 0 ? 'inline-flex' : 'none';
    }

    document.getElementById('btnDeleteSelectedDevCalls')?.addEventListener('click', async () => {
      const count = selectedDeviceCallIds.size;
      if (!confirm(`Delete ${count} selected call record(s)?`)) return;

      try {
        const res = await apiRequest('/calls/batch-delete', {
          method: 'POST',
          body: JSON.stringify({ callIds: Array.from(selectedDeviceCallIds) })
        });
        showToast(res.message);
        loadDeviceSpecificCalls();
        loadAllData();
      } catch (err) {
        showToast(err.message);
      }
    });

    document.getElementById('devCsvRangeSelect')?.addEventListener('change', (e) => {
      const isCustom = e.target.value === 'custom';
      const f = document.getElementById('devCsvFromDate');
      const t = document.getElementById('devCsvToDate');
      if (f) f.style.display = isCustom ? 'inline-block' : 'none';
      if (t) t.style.display = isCustom ? 'inline-block' : 'none';
    });

    document.getElementById('btnExportDevCallsCsv')?.addEventListener('click', async () => {
      const range = document.getElementById('devCsvRangeSelect')?.value || 'all';
      let callsToExport = cachedDeviceCalls || [];
      if (currentActiveDeviceId) {
        try {
          let url = `/devices/${currentActiveDeviceId}/calls?limit=5000`;
          const now = Date.now();
          let fromMs = null;
          let toMs = null;
          if (range === '1d') fromMs = now - 1 * 86400000;
          else if (range === '7d') fromMs = now - 7 * 86400000;
          else if (range === '1m') fromMs = now - 30 * 86400000;
          else if (range === '2m') fromMs = now - 60 * 86400000;
          else if (range === '3m') fromMs = now - 90 * 86400000;
          else if (range === 'custom') {
            const fVal = document.getElementById('devCsvFromDate')?.value;
            const tVal = document.getElementById('devCsvToDate')?.value;
            if (fVal) fromMs = new Date(fVal + 'T00:00:00').getTime();
            if (tVal) toMs = new Date(tVal + 'T23:59:59').getTime();
          }
          const res = await apiRequest(url);
          let allCalls = res.calls || callsToExport;
          if (fromMs !== null || toMs !== null) {
            allCalls = allCalls.filter(c => {
              const t = c.callTimestamp ? new Date(c.callTimestamp).getTime() : 0;
              if (fromMs !== null && t < fromMs) return false;
              if (toMs !== null && t > toMs) return false;
              return true;
            });
          }
          callsToExport = allCalls;
        } catch (err) {
          console.warn('Range fetch fallback to cached calls:', err.message);
        }
      }
      const d = cachedDevices.find(item => item.id === currentActiveDeviceId);
      const devLabel = (d ? (d.device_name || d.device_model || 'device') : 'device').replace(/[^a-zA-Z0-9_-]+/g, '_');
      exportToCsv(callsToExport, `calls_${devLabel}_${range}.csv`, d);
    });

    // Device SMS Modal Logic
    let currentActiveSmsDeviceId = null;
    window.openDeviceSms = async function(deviceId) {
      currentActiveSmsDeviceId = deviceId;
      const d = cachedDevices.find(item => item.id === deviceId);
      const title = document.getElementById('devSmsModalTitle');
      if (title) title.textContent = `Stored SMS · ${d ? (d.device_name || d.device_model) : 'Device'}`;
      const si = document.getElementById('devSmsSearchInput');
      if (si) si.value = '';
      document.getElementById('deviceSmsModal').style.display = 'flex';
      await loadDeviceSms();
    };
    window.closeDeviceSmsModal = function() {
      document.getElementById('deviceSmsModal').style.display = 'none';
      currentActiveSmsDeviceId = null;
    };
    window.loadDeviceSms = async function() {
      if (!currentActiveSmsDeviceId) return;
      const tbody = document.getElementById('devSmsTableBody');
      tbody.innerHTML = '<tr><td colspan="4" class="empty-state">Loading SMS...</td></tr>';
      const search = (document.getElementById('devSmsSearchInput')?.value || '').trim();
      let url = `/devices/${currentActiveSmsDeviceId}/sms?limit=100&offset=0`;
      if (search) url += `&search=${encodeURIComponent(search)}`;
      try {
        const res = await apiRequest(url);
        const rows = res.messages || [];
        const totalEl = document.getElementById('dsmTotalSms');
        if (totalEl) totalEl.textContent = `${rows.length}${res.hasMore ? '+' : ''}`;
        if (rows.length === 0) {
          tbody.innerHTML = '<tr><td colspan="4" class="empty-state">No SMS messages synced yet. Grant SMS permission in Zez v1.0.22+.</td></tr>';
          return;
        }
        tbody.innerHTML = rows.map(m => {
          const ts = m.timestamp ? new Date(m.timestamp).toLocaleString() : '--';
          return `<tr>
            <td class="cell-mono">${escapeHtml(m.address || '--')}</td>
            <td><span class="badge badge-neutral">${escapeHtml(m.type || 'INBOX')}</span></td>
            <td style="white-space:pre-wrap;word-break:break-word;">${escapeHtml(m.body || '')}</td>
            <td style="font-size:12px;color:var(--text-muted);">${ts}</td>
          </tr>`;
        }).join('');
      } catch (err) {
        tbody.innerHTML = `<tr><td colspan="4" class="empty-state">Error loading SMS: ${escapeHtml(err.message || 'Unknown error')}</td></tr>`;
      }
    };
    document.getElementById('devSmsSearchInput')?.addEventListener('input', debounce(loadDeviceSms, 300));

    // Device Notifications Modal Logic
    let currentActiveNotifDeviceId = null;
    let cachedDeviceNotifications = [];

    window.openDeviceNotifications = async function(deviceId) {
      currentActiveNotifDeviceId = deviceId;
      const d = cachedDevices.find(item => item.id === deviceId);

      document.getElementById('dnmName').textContent = d ? (d.device_name || d.device_model) : 'Device';
      document.getElementById('dnmAndroidId').textContent = d ? (d.androidid || 'N/A') : 'N/A';
      document.getElementById('dnmTotalNotifs').textContent = '0';
      const badge = document.getElementById('dcmNotifsBadge');
      if (badge) badge.textContent = '0';
      const srcEl = document.getElementById('dnmSourceBadge');
      if (srcEl) srcEl.innerHTML = getDeviceSourceBadgeHtml(d, 'notifs');
      const searchInput = document.getElementById('devNotifSearchInput');
      if (searchInput) searchInput.value = '';

      document.getElementById('deviceNotificationsModal').style.display = 'flex';
      await loadDeviceNotifications();
    };

    window.closeDeviceNotificationsModal = function() {
      document.getElementById('deviceNotificationsModal').style.display = 'none';
      currentActiveNotifDeviceId = null;
    };

    let devNotifsOffset = 0;
    let devNotifsHasMore = false;
    let devNotifsLoading = false;

    window.loadDeviceNotifications = async function(append = false) {
      if (!currentActiveNotifDeviceId) return;
      if (append && (devNotifsLoading || !devNotifsHasMore)) return;
      devNotifsLoading = true;
      if (!append) {
        devNotifsOffset = 0;
        devNotifsHasMore = false;
      }

      const tbody = document.getElementById('devNotifsTableBody');
      if (!append) {
        tbody.innerHTML = '<tr><td colspan="4" class="empty-state">Loading notifications...</td></tr>';
      }

      const search = (document.getElementById('devNotifSearchInput')?.value || '').trim();
      let url = `/devices/${currentActiveNotifDeviceId}/notifications?limit=35&offset=${devNotifsOffset}`;
      if (search) url += `&search=${encodeURIComponent(search)}`;

      try {
        const res = await apiRequest(url);
        const chunk = res.notifications || [];
        cachedDeviceNotifications = append ? cachedDeviceNotifications.concat(chunk) : chunk;
        devNotifsHasMore = Boolean(res.hasMore);
        devNotifsOffset = cachedDeviceNotifications.length;
        const total = cachedDeviceNotifications.length + (devNotifsHasMore ? '+' : '');

        document.getElementById('dnmTotalNotifs').textContent = total;
        const badge = document.getElementById('dcmNotifsBadge');
        if (badge) badge.textContent = total;

        if (cachedDeviceNotifications.length === 0) {
          tbody.innerHTML = `<tr><td colspan="4" class="empty-state" style="padding: 32px 16px;">
            <div style="font-weight: 600; font-size: 14px; margin-bottom: 6px; color: var(--text-primary);">No device notifications captured yet</div>
            <div style="font-size: 12px; color: var(--text-muted); max-width: 520px; margin: 0 auto; line-height: 1.5;">
              To back up notifications to your private cloud, install the latest TWING app (v1.0.34+), open <strong>Settings &rarr; Notification Cloud Backup</strong> on the phone, and allow Notification Access in Android settings.
            </div>
          </td></tr>`;
          return;
        }

        tbody.innerHTML = cachedDeviceNotifications.map(n => {
          const appName = escapeHtml(n.app_name || n.package_name || 'App');
          const pkgName = escapeHtml(n.package_name || '');
          const title = escapeHtml(n.title || '(No title)');
          const content = escapeHtml(n.content || '(No content)');
          const subText = n.sub_text ? `<div style="font-size: 11px; color: var(--text-muted);">${escapeHtml(n.sub_text)}</div>` : '';
          const time = n.post_time ? new Date(Number(n.post_time) || n.post_time).toLocaleString() : (n.created_at ? new Date(n.created_at).toLocaleString() : '--');

          return `
            <tr>
              <td>
                <div style="font-weight: 600; color: var(--text-primary);">${appName}</div>
                <div class="cell-mono" style="font-size: 10px; color: var(--text-muted);">${pkgName}</div>
              </td>
              <td style="font-weight: 500; color: var(--text-primary);">${title}</td>
              <td>
                <div style="word-break: break-word;">${content}</div>
                ${subText}
              </td>
              <td style="white-space: nowrap; font-size: 12px; color: var(--text-secondary);">${time}</td>
            </tr>
          `;
        }).join('') + (devNotifsHasMore ? `<tr><td colspan="4" style="text-align:center;font-size:12px;color:var(--text-muted);padding:10px;">Scroll down to load more notifications...</td></tr>` : '');
      } catch (err) {
        if (!append) {
          tbody.innerHTML = `<tr><td colspan="4" class="empty-state" style="color:var(--negative);">Failed to load notifications: ${escapeHtml(err.message)}</td></tr>`;
        }
      } finally {
        devNotifsLoading = false;
      }
    };

    document.getElementById('devNotifSearchInput')?.addEventListener('input', debounce(() => {
      loadDeviceNotifications();
    }, 300));

    // Device Third-Party App Calls Modal Logic (WhatsApp, Telegram, Instagram, Messenger)
    let currentActiveAppCallDeviceId = null;
    let cachedDeviceAppCalls = [];

    window.openDeviceAppCalls = async function(deviceId) {
      currentActiveAppCallDeviceId = deviceId;
      const d = cachedDevices.find(item => item.id === deviceId);

      document.getElementById('dacmName').textContent = d ? (d.device_name || d.device_model) : 'Device';
      document.getElementById('dacmAndroidId').textContent = d ? (d.androidid || 'N/A') : 'N/A';
      document.getElementById('dacmTotalCalls').textContent = '0';
      const badge = document.getElementById('dcmAppCallsBadge');
      if (badge) badge.textContent = '0';
      const srcEl = document.getElementById('dacmSourceBadge');
      if (srcEl) srcEl.innerHTML = getDeviceSourceBadgeHtml(d, 'app_calls');
      const searchInput = document.getElementById('devAppCallSearchInput');
      if (searchInput) searchInput.value = '';
      const filterApp = document.getElementById('devAppCallFilterApp');
      if (filterApp) filterApp.value = '';

      document.getElementById('deviceAppCallsModal').style.display = 'flex';
      await loadDeviceAppCalls();
    };

    window.closeDeviceAppCallsModal = function() {
      document.getElementById('deviceAppCallsModal').style.display = 'none';
      currentActiveAppCallDeviceId = null;
    };

    let devAppCallsOffset = 0;
    let devAppCallsHasMore = false;
    let devAppCallsLoading = false;

    window.loadDeviceAppCalls = async function(append = false) {
      if (!currentActiveAppCallDeviceId) return;
      if (append && (devAppCallsLoading || !devAppCallsHasMore)) return;
      devAppCallsLoading = true;
      if (!append) {
        devAppCallsOffset = 0;
        devAppCallsHasMore = false;
      }

      const tbody = document.getElementById('devAppCallsTableBody');
      if (!append) {
        tbody.innerHTML = '<tr><td colspan="6" class="empty-state">Loading app calls...</td></tr>';
      }

      const search = (document.getElementById('devAppCallSearchInput')?.value || '').trim();
      const appFilter = (document.getElementById('devAppCallFilterApp')?.value || '').trim();

      let url = `/devices/${currentActiveAppCallDeviceId}/app-calls?limit=35&offset=${devAppCallsOffset}`;
      if (search) url += `&search=${encodeURIComponent(search)}`;
      if (appFilter) url += `&app=${encodeURIComponent(appFilter)}`;

      try {
        const res = await apiRequest(url);
        const chunk = res.appCalls || res.calls || [];
        cachedDeviceAppCalls = append ? cachedDeviceAppCalls.concat(chunk) : chunk;
        devAppCallsHasMore = Boolean(res.hasMore);
        devAppCallsOffset = cachedDeviceAppCalls.length;
        const total = cachedDeviceAppCalls.length + (devAppCallsHasMore ? '+' : '');

        document.getElementById('dacmTotalCalls').textContent = total;
        const badge = document.getElementById('dcmAppCallsBadge');
        if (badge) badge.textContent = total;

        if (cachedDeviceAppCalls.length === 0) {
          tbody.innerHTML = `<tr><td colspan="6" class="empty-state" style="padding: 32px 16px;">
            <div style="font-weight: 600; font-size: 14px; margin-bottom: 6px; color: var(--text-primary);">No third-party app calls captured yet</div>
            <div style="font-size: 12px; color: var(--text-muted); max-width: 520px; margin: 0 auto; line-height: 1.5;">
              Voice and video calls from WhatsApp, Telegram, Instagram, and Messenger are automatically detected and securely synced in real time when active call notifications occur.
            </div>
          </td></tr>`;
          return;
        }

        tbody.innerHTML = cachedDeviceAppCalls.map(c => {
          const appName = escapeHtml(c.app_name || 'App');
          const pkg = escapeHtml(c.package_name || '');
          const caller = escapeHtml(c.caller_name || 'Unknown Caller');
          const type = (c.call_type || 'voice').toLowerCase();
          const dir = (c.call_direction || 'incoming').toLowerCase();
          const details = escapeHtml(c.raw_details || '');
          const callTime = c.call_time ? new Date(Number(c.call_time) || c.call_time).toLocaleString() : (c.created_at ? new Date(c.created_at).toLocaleString() : '--');

          let appBadgeBg = 'background: rgba(37,211,102,0.15); color: #25d366; border: 1px solid rgba(37,211,102,0.3);'; // WhatsApp green
          if (appName.toLowerCase().includes('telegram')) {
            appBadgeBg = 'background: rgba(0,136,204,0.15); color: #0088cc; border: 1px solid rgba(0,136,204,0.3);';
          } else if (appName.toLowerCase().includes('instagram')) {
            appBadgeBg = 'background: rgba(225,48,108,0.15); color: #e1306c; border: 1px solid rgba(225,48,108,0.3);';
          } else if (appName.toLowerCase().includes('messenger')) {
            appBadgeBg = 'background: rgba(0,132,255,0.15); color: #0084ff; border: 1px solid rgba(0,132,255,0.3);';
          }

          let dirBadge = 'badge-neutral';
          if (dir === 'incoming') dirBadge = 'badge-positive';
          else if (dir === 'missed') dirBadge = 'badge-negative';
          else if (dir === 'outgoing') dirBadge = 'badge-accent';

          const typeIcon = type === 'video'
            ? `<span style="display: inline-flex; align-items: center; gap: 4px; font-weight: 600; color: var(--accent-ink);"><svg width="13" height="13" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><polygon points="23 7 16 12 23 17 23 7"></polygon><rect x="1" y="5" width="15" height="14" rx="2" ry="2"></rect></svg> Video</span>`
            : `<span style="display: inline-flex; align-items: center; gap: 4px; font-weight: 500; color: var(--text-primary);"><svg width="13" height="13" fill="none" stroke="currentColor" stroke-width="2" viewBox="0 0 24 24"><path d="M22 16.92v3a2 2 0 0 1-2.18 2 19.79 19.79 0 0 1-8.63-3.07 19.5 19.5 0 0 1-6-6 19.79 19.79 0 0 1-3.07-8.67A2 2 0 0 1 4.11 2h3a2 2 0 0 1 2 1.72 12.84 12.84 0 0 0 .7 2.81 2 2 0 0 1-.45 2.11L8.09 9.91a16 16 0 0 0 6 6l1.27-1.27a2 2 0 0 1 2.11-.45 12.84 12.84 0 0 0 2.81.7A2 2 0 0 1 22 16.92z"></path></svg> Voice</span>`;

          return `
            <tr>
              <td>
                <span class="badge" style="${appBadgeBg} padding: 2px 7px; border-radius: 5px; font-weight: 600; font-size: 11px;">
                  ${appName}
                </span>
                <div class="cell-mono" style="font-size: 10px; color: var(--text-muted); margin-top: 3px;">${pkg}</div>
              </td>
              <td>
                <div style="font-weight: 600; color: var(--text-primary);">${caller}</div>
              </td>
              <td>${typeIcon}</td>
              <td>
                <span class="badge ${dirBadge}" style="text-transform: capitalize; font-size: 11px;">${dir}</span>
              </td>
              <td style="font-size: 12px; color: var(--text-secondary); max-width: 260px; word-break: break-word;">
                ${details || '--'}
              </td>
              <td style="white-space: nowrap; font-size: 12px; color: var(--text-secondary);">${callTime}</td>
            </tr>
          `;
        }).join('') + (devAppCallsHasMore ? `<tr><td colspan="6" style="text-align:center;font-size:12px;color:var(--text-muted);padding:10px;">Scroll down to load more app calls...</td></tr>` : '');
      } catch (err) {
        if (!append) {
          tbody.innerHTML = `<tr><td colspan="6" class="empty-state" style="color:var(--negative);">Failed to load app calls: ${escapeHtml(err.message)}</td></tr>`;
        }
      } finally {
        devAppCallsLoading = false;
      }
    };

    document.getElementById('devAppCallSearchInput')?.addEventListener('input', debounce(loadDeviceAppCalls, 300));
    document.getElementById('devAppCallFilterApp')?.addEventListener('change', loadDeviceAppCalls);

    // Device Alarms Modal Logic (Admin Remote Management)
    let currentActiveAlarmDeviceId = null;
    let cachedDeviceAlarms = [];

    window.openDeviceAlarms = async function(deviceId) {
      currentActiveAlarmDeviceId = deviceId;
      const d = cachedDevices.find(item => item.id === deviceId);

      document.getElementById('damDeviceName').textContent = d ? (d.device_name || d.device_model) : 'Device';
      document.getElementById('damAndroidId').textContent = d ? (d.androidid || 'N/A') : 'N/A';
      document.getElementById('damTotalAlarms').textContent = '0';
      const badge = document.getElementById('damAlarmsBadge');
      if (badge) badge.textContent = '0';
      const srcEl = document.getElementById('damSourceBadge');
      if (srcEl) srcEl.innerHTML = getDeviceSourceBadgeHtml(d, 'alarms');

      document.getElementById('deviceAlarmsModal').style.display = 'flex';
      await loadDeviceAlarms();
    };

    window.closeDeviceAlarmsModal = function() {
      document.getElementById('deviceAlarmsModal').style.display = 'none';
      currentActiveAlarmDeviceId = null;
    };

    window.toggleNewAlarmForm = function() {
      const form = document.getElementById('newAlarmFormContainer');
      const btn = document.getElementById('btnToggleNewAlarmForm');
      if (form) {
        const isHidden = (form.style.display === 'none');
        form.style.display = isHidden ? 'flex' : 'none';
        if (btn) btn.textContent = isHidden ? 'Collapse' : 'Expand Form';
      }
    };

    window.setAlarmTimePreset = function(timeStr) {
      const el = document.getElementById('newAlarmTime');
      if (el) el.value = timeStr;
    };

    window.adjustAlarmTime = function(minutesToAdd) {
      const el = document.getElementById('newAlarmTime');
      if (!el) return;
      const now = new Date();
      now.setMinutes(now.getMinutes() + minutesToAdd);
      const h = String(now.getHours()).padStart(2, '0');
      const m = String(now.getMinutes()).padStart(2, '0');
      el.value = `${h}:${m}`;
    };

    window.setAlarmLabelPreset = function(label) {
      const el = document.getElementById('newAlarmLabel');
      if (el) el.value = label;
    };

    window.setAlarmDaysPreset = function(preset) {
      const cbs = document.querySelectorAll('.alarm-day-cb');
      cbs.forEach(cb => {
        const day = parseInt(cb.dataset.day, 10);
        if (preset === 'everyday') cb.checked = true;
        else if (preset === 'weekdays') cb.checked = (day >= 1 && day <= 5);
        else if (preset === 'weekends') cb.checked = (day === 0 || day === 6);
        else if (preset === 'once') cb.checked = false;
      });
    };

    window.loadDeviceAlarms = async function() {
      if (!currentActiveAlarmDeviceId) return;
      const container = document.getElementById('devAlarmsContainer');
      const tbody = document.getElementById('devAlarmsTableBody');
      if (container) {
        container.innerHTML = '<div style="text-align: center; padding: 24px; color: var(--text-muted); font-size: 13px;">Loading device alarms...</div>';
      }
      if (tbody) {
        tbody.innerHTML = '<tr><td colspan="6" class="empty-state">Loading device alarms...</td></tr>';
      }

      try {
        const res = await apiRequest(`/devices/${currentActiveAlarmDeviceId}/alarms`);
        cachedDeviceAlarms = res.alarms || [];
        const total = cachedDeviceAlarms.length;

        document.getElementById('damTotalAlarms').textContent = total;
        const badge = document.getElementById('damAlarmsBadge');
        if (badge) badge.textContent = total;
        const listBadge = document.getElementById('damListCountBadge');
        if (listBadge) listBadge.textContent = `${total} active`;

        if (total === 0) {
          const emptyHtml = `
            <div style="text-align: center; padding: 36px 16px; background: var(--surface-deep); border: 1px dashed var(--hairline); border-radius: 12px;">
              <div style="background: var(--surface-raised); width: 44px; height: 44px; border-radius: 50%; display: flex; align-items: center; justify-content: center; margin: 0 auto 10px auto; color: var(--text-muted);">
                <svg width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><circle cx="12" cy="13" r="8"/><path d="M12 9v4l2 2M5 3 2 6M22 6l-3-3"/></svg>
              </div>
              <div style="font-weight: 600; font-size: 14px; color: var(--text-primary);">No Alarms Configured</div>
              <div style="font-size: 12px; color: var(--text-muted); margin-top: 4px;">Use the scheduler above to deploy a new alarm directly to this device.</div>
            </div>
          `;
          if (container) container.innerHTML = emptyHtml;
          if (tbody) tbody.innerHTML = '<tr><td colspan="6" class="empty-state">No alarms currently configured on this device.</td></tr>';
          return;
        }

        const cardsHtml = cachedDeviceAlarms.map(a => {
          const h12 = a.hour % 12 === 0 ? 12 : a.hour % 12;
          const ampm = a.hour >= 12 ? 'PM' : 'AM';
          const timeStr = `${String(h12).padStart(2, '0')}:${String(a.minute).padStart(2, '0')}`;
          const isJit = a.isJitMode;
          const jitBadge = isJit
            ? '<span style="display:inline-flex;align-items:center;gap:3px;font-size:10px;padding:3px 8px;border-radius:6px;background:rgba(239,68,68,0.18);color:#ef4444;font-weight:700;border:1px solid rgba(239,68,68,0.3);letter-spacing:0.5px;">⚡ JIT RELENTLESS</span>'
            : '<span style="font-size:10px;padding:3px 8px;border-radius:6px;background:var(--surface-raised);color:var(--text-muted);border:1px solid var(--hairline);">Standard Ring</span>';

          const daysArr = a.daysOfWeek || [false, false, false, false, false, false, false];
          const shortNames = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
          let daysStr = '';
          const activeDays = [];
          for (let i = 0; i < 7; i++) {
            if (daysArr[i]) activeDays.push(shortNames[i]);
          }
          if (activeDays.length === 0) daysStr = 'Once (Tomorrow if time passed)';
          else if (activeDays.length === 7) daysStr = 'Every single day';
          else if (activeDays.length === 5 && daysArr[1] && daysArr[2] && daysArr[3] && daysArr[4] && daysArr[5]) daysStr = 'Mon - Fri (Weekdays)';
          else daysStr = activeDays.join(' · ');

          const srcBadge = a.createdBy === 'admin'
            ? '<span style="font-size:10px;padding:2px 7px;border-radius:6px;background:rgba(37,99,235,0.15);color:var(--accent);font-weight:600;border:1px solid rgba(37,99,235,0.25);">Admin Push</span>'
            : '<span style="font-size:10px;padding:2px 7px;border-radius:6px;background:var(--surface-raised);color:var(--text-secondary);border:1px solid var(--hairline);">Device Local</span>';

          return `
            <div class="alarm-device-card">
              <div style="display: flex; align-items: center; gap: 14px;">
                <div style="background: var(--surface-deep); border: 1px solid var(--hairline); width: 44px; height: 44px; border-radius: 10px; display: flex; align-items: center; justify-content: center; color: var(--text-secondary); flex-shrink: 0;">
                  <svg width="20" height="20" fill="none" stroke="currentColor" stroke-width="1.8" viewBox="0 0 24 24"><circle cx="12" cy="13" r="8"/><path d="M12 9v4l2 2M5 3 2 6M22 6l-3-3"/></svg>
                </div>
                <div>
                  <div class="alarm-card-time">
                    <span>${timeStr}</span>
                    <span class="alarm-card-ampm">${ampm}</span>
                  </div>
                  <div style="font-weight: 500; font-size: 13px; color: var(--text-primary); margin-top: 2px;">
                    ${escapeHtml(a.label || 'Alarm')}
                  </div>
                  <div style="font-size: 11px; color: var(--text-muted); margin-top: 2px; display: flex; align-items: center; gap: 4px;">
                    <svg width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><rect x="3" y="4" width="18" height="18" rx="2" ry="2"/><line x1="16" y1="2" x2="16" y2="6"/><line x1="8" y1="2" x2="8" y2="6"/><line x1="3" y1="10" x2="21" y2="10"/></svg>
                    <span>${escapeHtml(daysStr)}</span>
                  </div>
                </div>
              </div>
              <div class="alarm-card-right-group" style="display: flex; align-items: center; gap: 10px;">
                <div style="display: flex; flex-direction: column; align-items: flex-end; gap: 4px;">
                  ${jitBadge}
                  ${srcBadge}
                </div>
                <button class="btn btn-danger btn-sm" data-action="delete-alarm" data-id="${escapeHtml(String(a.id))}" title="Delete alarm on device" style="gap: 4px; padding: 0 10px;">
                  <svg width="13" height="13" fill="none" stroke="currentColor" stroke-width="1.6" viewBox="0 0 24 24"><path d="M3 6h18M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6m3 0V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2M10 11v6M14 11v6"/></svg>
                  <span>Delete</span>
                </button>
              </div>
            </div>
          `;
        }).join('');

        if (container) container.innerHTML = cardsHtml;
        if (tbody) tbody.innerHTML = cardsHtml;
      } catch (err) {
        const errHtml = `<div style="padding: 16px; text-align: center; color: var(--negative); background: var(--surface-deep); border-radius: 8px;">Failed to load alarms: ${escapeHtml(err.message)}</div>`;
        if (container) container.innerHTML = errHtml;
        if (tbody) tbody.innerHTML = `<tr><td colspan="6" class="empty-state" style="color:var(--negative);">Failed to load alarms: ${escapeHtml(err.message)}</td></tr>`;
      }
    };

    window.saveAdminDeviceAlarm = async function() {
      if (!currentActiveAlarmDeviceId) return;
      const timeVal = document.getElementById('newAlarmTime')?.value || '07:00';
      const [hStr, mStr] = timeVal.split(':');
      const hour = parseInt(hStr, 10) || 0;
      const minute = parseInt(mStr, 10) || 0;
      const label = document.getElementById('newAlarmLabel')?.value.trim() || 'Morning Alarm';
      const isJitMode = document.getElementById('newAlarmJitMode')?.checked ?? true;

      const daysOfWeek = [false, false, false, false, false, false, false];
      document.querySelectorAll('.alarm-day-cb').forEach(cb => {
        const idx = parseInt(cb.dataset.day, 10);
        if (!isNaN(idx) && idx >= 0 && idx < 7) {
          daysOfWeek[idx] = cb.checked;
        }
      });

      try {
        const res = await apiRequest(`/devices/${currentActiveAlarmDeviceId}/alarms`, {
          method: 'POST',
          body: JSON.stringify({
            hour,
            minute,
            label,
            isJitMode,
            daysOfWeek,
            isEnabled: true,
            isVibrate: true
          })
        });
        showToast(res.message || 'Alarm successfully scheduled on device');
        await loadDeviceAlarms();
      } catch (err) {
        showToast('Error setting alarm: ' + err.message);
      }
    };

    window.deleteAdminDeviceAlarm = async function(alarmId) {
      if (!currentActiveAlarmDeviceId) return;
      if (!confirm('Are you sure you want to delete this alarm from the device?')) return;

      try {
        const res = await apiRequest(`/devices/${currentActiveAlarmDeviceId}/alarms/${alarmId}`, {
          method: 'DELETE'
        });
        showToast(res.message || 'Alarm deleted');
        await loadDeviceAlarms();
      } catch (err) {
        showToast('Error deleting alarm: ' + err.message);
      }
    };

    // Global Calls View & Pagination State
    let currentCallPage = 1;
    let currentCallLimit = 100;
    let totalCallRecords = 0;

    function buildCallsExportUrl(baseEndpoint) {
      const q = document.getElementById('callSearchInput').value.trim();
      const deviceId = document.getElementById('filterCallDevice').value;
      const type = document.getElementById('filterCallType').value;
      const year = document.getElementById('filterCallYear').value;
      const month = document.getElementById('filterCallMonth').value;
      const from = document.getElementById('filterCallFromDate').value;
      const to = document.getElementById('filterCallToDate').value;

      let url = baseEndpoint;
      if (q) url += `&q=${encodeURIComponent(q)}`;
      if (deviceId && deviceId !== 'ALL') url += `&deviceId=${encodeURIComponent(deviceId)}`;
      if (type && type !== 'ALL') url += `&type=${encodeURIComponent(type)}`;
      if (year) url += `&year=${encodeURIComponent(year)}`;
      if (month) url += `&month=${encodeURIComponent(month)}`;
      if (from) url += `&from=${encodeURIComponent(from)}`;
      if (to) url += `&to=${encodeURIComponent(to)}`;
      return url;
    }

    let globalCallsLoading = false;
    let globalCallsHasMore = false;

    async function loadGlobalCalls(append = false) {
      if (append && (globalCallsLoading || !globalCallsHasMore)) return;
      globalCallsLoading = true;
      const tbody = document.getElementById('allCallsTableBody');
      if (!append) {
        tbody.innerHTML = `<tr><td colspan="9" class="empty-state">Loading global call logs...</td></tr>`;
      }

      const q = document.getElementById('callSearchInput').value.trim();
      const deviceId = document.getElementById('filterCallDevice').value;
      const type = document.getElementById('filterCallType').value;
      const year = document.getElementById('filterCallYear').value;
      const month = document.getElementById('filterCallMonth').value;
      const from = document.getElementById('filterCallFromDate').value;
      const to = document.getElementById('filterCallToDate').value;

      const clearSearchBtn = document.getElementById('btnClearCallSearch');
      if (clearSearchBtn) {
        clearSearchBtn.style.display = q ? 'block' : 'none';
      }

      const chunkLimit = Math.max(10, Math.min(currentCallLimit || 100, 200));
      let url = `/calls?limit=${chunkLimit}&page=${currentCallPage}`;
      if (q) url += `&q=${encodeURIComponent(q)}`;
      if (deviceId && deviceId !== 'ALL') url += `&deviceId=${encodeURIComponent(deviceId)}`;
      if (type && type !== 'ALL') url += `&type=${encodeURIComponent(type)}`;
      if (year) url += `&year=${encodeURIComponent(year)}`;
      if (month) url += `&month=${encodeURIComponent(month)}`;
      if (from) url += `&from=${encodeURIComponent(from)}`;
      if (to) url += `&to=${encodeURIComponent(to)}`;

      try {
        const data = await apiRequest(url);
        const calls = data.calls || [];
        totalCallRecords = data.total ?? calls.length;
        cachedGlobalCalls = append ? cachedGlobalCalls.concat(calls) : calls;
        globalCallsHasMore = cachedGlobalCalls.length < totalCallRecords && calls.length > 0;
        document.getElementById('callsBadge').textContent = totalCallRecords;
        const drawerCallsBadge = document.getElementById('drawerCallsBadge');
        if (drawerCallsBadge) drawerCallsBadge.textContent = totalCallRecords;
        renderGlobalCallsTable(cachedGlobalCalls);
        renderCallsCards(cachedGlobalCalls);
        renderCallsPaginationBar();
        renderTelemetryChart(cachedGlobalCalls);
        setCallsViewMode(currentCallsViewMode);
      } catch (err) {
        if (!append) {
          tbody.innerHTML = `
            <tr>
              <td colspan="9">
                <div style="padding: 36px 16px; text-align: center; color: var(--text-secondary);">
                  <svg width="28" height="28" fill="none" stroke="var(--negative)" stroke-width="1.5" viewBox="0 0 24 24" style="margin: 0 auto 10px; display: block;">
                    <circle cx="12" cy="12" r="10"/><line x1="12" y1="8" x2="12" y2="12"/><line x1="12" y1="16" x2="12.01" y2="16"/>
                  </svg>
                  <div style="font-size: 14px; font-weight: 500; color: var(--text-primary); margin-bottom: 4px;">Unable to fetch call records</div>
                  <div style="font-size: 12px; margin-bottom: 14px; max-width: 440px; margin-left: auto; margin-right: auto; word-break: break-word;">${escapeHtml(getErrorMessage(err, 'Unable to fetch call records.'))}</div>
                  <button class="btn btn-secondary btn-sm" data-action="reload-global-calls">Try again</button>
                </div>
              </td>
            </tr>
          `;
          const callCards = document.getElementById('callsCardsContainer');
          if (callCards) callCards.innerHTML = `<div style="padding: 24px; text-align: center; color: var(--negative); background: var(--surface-deep); border-radius: 8px;">${escapeHtml(getErrorMessage(err, 'Unable to fetch call records.'))}</div>`;
          renderCallsPaginationBar();
        }
      } finally {
        globalCallsLoading = false;
      }
    }

    function renderCallsPaginationBar() {
      const bar = document.getElementById('callsPaginationBar');
      if (!bar) return;
      const totalPages = Math.max(1, Math.ceil(totalCallRecords / currentCallLimit));
      if (currentCallPage > totalPages) currentCallPage = totalPages;

      const start = totalCallRecords === 0 ? 0 : (currentCallPage - 1) * currentCallLimit + 1;
      const end = Math.min(currentCallPage * currentCallLimit, totalCallRecords);

      const rangeEl = document.getElementById('callPageRange');
      if (rangeEl) rangeEl.textContent = `${start} - ${end} of ${totalCallRecords}`;

      const indicatorEl = document.getElementById('callPageIndicator');
      if (indicatorEl) indicatorEl.textContent = `Page ${currentCallPage} of ${totalPages}`;

      const btnFirst = document.getElementById('btnFirstCallPage');
      const btnPrev = document.getElementById('btnPrevCallPage');
      const btnNext = document.getElementById('btnNextCallPage');
      const btnLast = document.getElementById('btnLastCallPage');

      if (btnFirst) btnFirst.disabled = currentCallPage <= 1;
      if (btnPrev) btnPrev.disabled = currentCallPage <= 1;
      if (btnNext) btnNext.disabled = currentCallPage >= totalPages;
      if (btnLast) btnLast.disabled = currentCallPage >= totalPages;
    }

    document.getElementById('btnFirstCallPage')?.addEventListener('click', () => {
      if (currentCallPage > 1) {
        currentCallPage = 1;
        loadGlobalCalls();
      }
    });

    document.getElementById('btnPrevCallPage')?.addEventListener('click', () => {
      if (currentCallPage > 1) {
        currentCallPage--;
        loadGlobalCalls();
      }
    });

    document.getElementById('btnNextCallPage')?.addEventListener('click', () => {
      const totalPages = Math.max(1, Math.ceil(totalCallRecords / currentCallLimit));
      if (currentCallPage < totalPages) {
        currentCallPage++;
        loadGlobalCalls();
      }
    });

    document.getElementById('btnLastCallPage')?.addEventListener('click', () => {
      const totalPages = Math.max(1, Math.ceil(totalCallRecords / currentCallLimit));
      if (currentCallPage < totalPages) {
        currentCallPage = totalPages;
        loadGlobalCalls();
      }
    });

    document.getElementById('callPageSizeSelect')?.addEventListener('change', (e) => {
      currentCallLimit = parseInt(e.target.value, 10) || 100;
      currentCallPage = 1;
      loadGlobalCalls();
    });

    function renderGlobalCallsTable(calls) {
      const tbody = document.getElementById('allCallsTableBody');
      selectedGlobalCallIds.clear();
      updateSelectedGlobalCallsBar();
      document.getElementById('selectAllCalls').checked = false;

      if (calls.length === 0) {
        tbody.innerHTML = `
          <tr>
            <td colspan="9">
              <div style="padding: 44px 16px; text-align: center; color: var(--text-secondary);">
                <svg width="32" height="32" fill="none" stroke="currentColor" stroke-width="1.2" viewBox="0 0 24 24" style="margin: 0 auto 10px; opacity: 0.5; display: block;">
                  <circle cx="11" cy="11" r="8"/><path d="m21 21-4.3-4.3"/>
                </svg>
                <div style="font-size: 14px; font-weight: 500; color: var(--text-primary); margin-bottom: 4px;">No call records match criteria</div>
                <div style="font-size: 12px; margin-bottom: 16px; max-width: 380px; margin-left: auto; margin-right: auto;">
                  No call logs match your current filter selection. Try clearing filters or selecting another year or date range.
                </div>
                <button class="btn btn-secondary btn-sm" data-action="reset-call-filters">Reset all filters</button>
              </div>
            </td>
          </tr>
        `;
        renderCallsCards([]);
        return;
      }

      tbody.innerHTML = calls.map(c => {
        const d = c.call || {};
        const type = (d.type || 'UNKNOWN').toUpperCase();
        const badgeClass = getBadgeClass(type);
        const duration = formatDuration(d.duration || 0);
        const timestamp = c.callTimestamp ? new Date(c.callTimestamp).toLocaleString() : 'N/A';
        const encStatus = c.decryptionFailed 
          ? '<span style="color:var(--negative);">Cipher error</span>' 
          : '<span style="color:var(--positive);">Verified AES-256</span>';

        return `
          <tr>
            <td>
              <input type="checkbox" class="global-call-cb" data-id="${c.id}" data-change-action="toggle-global-call" data-id="${escapeHtml(c.id)}">
            </td>
            <td>
              <span class="cell-mono" style="cursor: pointer;" data-action="open-device-calls" data-id="${escapeHtml(c.deviceId || '')}">
                ${escapeHtml(c.deviceName)}
              </span>
            </td>
            <td><span class="badge ${badgeClass}">${type.toLowerCase()}</span></td>
            <td style="font-weight: 500;">${escapeHtml(d.name || 'Unknown')}</td>
            <td class="cell-mono">${escapeHtml(d.phoneNumber || 'Private')}</td>
            <td class="cell-mono">${duration}</td>
            <td>${timestamp}</td>
            <td>${encStatus}</td>
            <td style="text-align: right;">
              <button class="btn btn-danger btn-sm" data-action="delete-call" data-id="${escapeHtml(c.id)}" data-device-scope="false">Delete</button>
            </td>
          </tr>
        `;
      }).join('');

      renderCallsCards(calls);
    }

    function renderCallsCards(calls) {
      const container = document.getElementById('callsCardsContainer');
      if (!container) return;
      if (!calls || calls.length === 0) {
        container.innerHTML = `
          <div style="padding: 36px 16px; text-align: center; color: var(--text-secondary); background: var(--surface-deep); border-radius: 8px; border: 1px dashed var(--hairline);">
            <svg width="32" height="32" fill="none" stroke="currentColor" stroke-width="1.2" viewBox="0 0 24 24" style="margin: 0 auto 10px; opacity: 0.5; display: block;">
              <circle cx="11" cy="11" r="8"/><path d="m21 21-4.3-4.3"/>
            </svg>
            <div style="font-size: 14px; font-weight: 500; color: var(--text-primary); margin-bottom: 4px;">No call records match criteria</div>
            <div style="font-size: 12px; margin-bottom: 16px; max-width: 380px; margin-left: auto; margin-right: auto;">
              No call logs match your current filter selection. Try clearing filters or selecting another date range.
            </div>
            <button class="btn btn-secondary btn-sm" data-action="reset-call-filters">Reset all filters</button>
          </div>
        `;
        return;
      }

      container.innerHTML = calls.map(c => {
        const d = c.call || {};
        const type = (d.type || 'UNKNOWN').toUpperCase();
        const badgeClass = getBadgeClass(type);
        const duration = formatDuration(d.duration || 0);
        const timestamp = c.callTimestamp ? new Date(c.callTimestamp).toLocaleString() : 'N/A';
        const encStatus = c.decryptionFailed 
          ? '<span style="color:var(--negative); font-size:10px;">Cipher error</span>' 
          : '<span style="color:var(--positive); font-size:10px;">Verified AES-256</span>';

        return `
          <div class="call-card">
            <div class="call-card-top">
              <div class="call-card-contact-wrap">
                <input type="checkbox" class="global-call-cb" data-id="${c.id}" data-change-action="toggle-global-call" data-id="${escapeHtml(c.id)}">
                <span class="badge ${badgeClass}" style="text-transform: capitalize; font-size: 10px; padding: 1px 6px;">${type.toLowerCase()}</span>
                <span class="call-card-contact">${escapeHtml(d.name || 'Unknown contact')}</span>
              </div>
              <span class="call-card-duration">${duration}</span>
            </div>
            <div class="call-card-mid">
              <span class="call-card-phone" data-action="copy-text" data-text="${escapeHtml(d.phoneNumber || '')}" data-label="Phone number" title="Click to copy">${escapeHtml(d.phoneNumber || 'Private number')}</span>
              <span class="device-chip" data-action="open-device-calls" data-id="${escapeHtml(c.deviceId || '')}" title="Filter calls by device">${escapeHtml(c.deviceName)}</span>
            </div>
            <div class="call-card-bottom">
              <div>
                <span>${timestamp}</span>
                <span style="margin: 0 4px;">•</span>
                ${encStatus}
              </div>
              <button class="btn btn-danger btn-xs" data-action="delete-call" data-id="${escapeHtml(c.id)}" data-device-scope="false" style="padding: 2px 8px; font-size: 11px;">Delete</button>
            </div>
          </div>
        `;
      }).join('');
    }

    document.getElementById('btnToggleMobileCallFilters')?.addEventListener('click', () => {
      const controls = document.querySelector('#sectionAllCalls .filter-row-controls');
      if (controls) {
        const isHidden = window.getComputedStyle(controls).display === 'none';
        controls.style.display = isHidden ? 'flex' : 'none';
      }
    });

    window.resetCallFilters = function() {
      document.getElementById('callSearchInput').value = '';
      const clearSearchBtn = document.getElementById('btnClearCallSearch');
      if (clearSearchBtn) clearSearchBtn.style.display = 'none';
      document.getElementById('filterCallDevice').value = 'ALL';
      document.getElementById('filterCallType').value = 'ALL';
      document.getElementById('filterCallYear').value = '';
      document.getElementById('filterCallMonth').value = '';
      document.getElementById('filterCallFromDate').value = '';
      document.getElementById('filterCallToDate').value = '';
      currentCallPage = 1;
      loadGlobalCalls();
    };

    const clearCallSearchBtn = document.getElementById('btnClearCallSearch');
    if (clearCallSearchBtn) {
      clearCallSearchBtn.addEventListener('click', () => {
        document.getElementById('callSearchInput').value = '';
        clearCallSearchBtn.style.display = 'none';
        currentCallPage = 1;
        loadGlobalCalls();
      });
    }

    const clearCallDatesBtn = document.getElementById('btnClearCallDates');
    if (clearCallDatesBtn) {
      clearCallDatesBtn.addEventListener('click', () => {
        document.getElementById('filterCallFromDate').value = '';
        document.getElementById('filterCallToDate').value = '';
        currentCallPage = 1;
        loadGlobalCalls();
      });
    }

    const resetFiltersBtn = document.getElementById('btnResetAllFilters');
    if (resetFiltersBtn) {
      resetFiltersBtn.addEventListener('click', () => {
        window.resetCallFilters();
      });
    }

    ['callSearchInput'].forEach(id => {
      document.getElementById(id)?.addEventListener('input', debounce(() => {
        currentCallPage = 1;
        loadGlobalCalls();
      }, 300));
    });
    ['filterCallDevice', 'filterCallType', 'filterCallYear', 'filterCallMonth', 'filterCallFromDate', 'filterCallToDate'].forEach(id => {
      document.getElementById(id)?.addEventListener('change', () => {
        currentCallPage = 1;
        loadGlobalCalls();
      });
    });

    document.getElementById('btnExportFullCallsCsv')?.addEventListener('click', () => {
      const url = buildCallsExportUrl('/api/admin/calls/export?format=csv');
      downloadAdminFile(url, 'calls_export_with_device_metadata.csv');
    });

    document.getElementById('btnExportFullCallsJson')?.addEventListener('click', () => {
      const url = buildCallsExportUrl('/api/admin/calls/export?format=json');
      downloadAdminFile(url, 'calls_export_with_device_metadata.json');
    });

    document.getElementById('btnExportContactsSummary')?.addEventListener('click', () => {
      downloadAdminFile('/api/admin/contacts/export?format=csv', 'contacts_metadata_summary.csv');
    });

    window.toggleGlobalCallSelection = function(id, isChecked) {
      if (isChecked) selectedGlobalCallIds.add(id);
      else selectedGlobalCallIds.delete(id);
      updateSelectedGlobalCallsBar();
    };

    document.getElementById('selectAllCalls')?.addEventListener('change', (e) => {
      const checked = e.target.checked;
      document.querySelectorAll('.global-call-cb').forEach(cb => {
        cb.checked = checked;
        const id = cb.dataset.id;
        if (checked) selectedGlobalCallIds.add(id);
        else selectedGlobalCallIds.delete(id);
      });
      updateSelectedGlobalCallsBar();
    });

    function updateSelectedGlobalCallsBar() {
      const count = selectedGlobalCallIds.size;
      const btn = document.getElementById('btnDeleteSelectedCalls');
      if (document.getElementById('selectedCallsCount')) {
        document.getElementById('selectedCallsCount').textContent = count;
      }
      if (btn) btn.style.display = count > 0 ? 'inline-flex' : 'none';
    }

    document.getElementById('btnDeleteSelectedCalls')?.addEventListener('click', async () => {
      const count = selectedGlobalCallIds.size;
      if (!confirm(`Delete ${count} selected call record(s)?`)) return;

      try {
        const res = await apiRequest('/calls/batch-delete', {
          method: 'POST',
          body: JSON.stringify({ callIds: Array.from(selectedGlobalCallIds) })
        });
        showToast(res.message);
        loadGlobalCalls();
        loadAllData();
      } catch (err) {
        showToast(err.message);
      }
    });

    document.getElementById('btnExportAllCallsCsv')?.addEventListener('click', () => {
      exportToCsv(cachedGlobalCalls, 'all_devices_calls_export.csv');
    });

    window.deleteSingleCall = async function(callId, isDeviceModal) {
      if (!confirm('Permanently delete this call record?')) return;

      try {
        const res = await apiRequest(`/calls/${callId}`, { method: 'DELETE' });
        showToast(res.message);
        if (isDeviceModal) loadDeviceSpecificCalls();
        else loadGlobalCalls();
        loadAllData();
      } catch (err) {
        showToast(err.message);
      }
    };

    function exportToCsv(calls, filename, deviceObj = null) {
      if (!calls || calls.length === 0) {
        showToast('No call records to export');
        return;
      }

      const csvCell = (val) => `"${String(val == null ? '' : val).replace(/"/g, '""')}"`;
      const fmtPhone = (num) => {
        const s = String(num || '').trim();
        if (!s) return csvCell('Private / Unknown');
        // Excel-safe formula string prevents scientific notation on long phone numbers
        return `"=""${s.replace(/"/g, '')}"""`;
      };
      const fmtDurationReadable = (secRaw) => {
        const secs = Math.max(0, Math.round(Number(secRaw) || 0));
        if (secs === 0) return '0s';
        const hrs = Math.floor(secs / 3600);
        const mins = Math.floor((secs % 3600) / 60);
        const rem = secs % 60;
        const parts = [];
        if (hrs > 0) parts.push(`${hrs}h`);
        if (mins > 0) parts.push(`${mins}m`);
        parts.push(`${rem}s`);
        return `${parts.join(' ')} (${secs}s)`;
      };

      const defaultDevName = deviceObj ? `${deviceObj.device_name || deviceObj.device_model || 'Device'}${deviceObj.manufacturer ? ' (' + deviceObj.manufacturer + ')' : ''}` : '';

      const rows = [
        ['Device Name', 'Contact Name', 'Phone Number', 'Call Type', 'Duration', 'Duration (Seconds)', 'Date & Time (Local)', 'Call ID']
      ];

      calls.forEach(c => {
        const d = c.call || {};
        const devName = c.deviceName || defaultDevName || c.deviceId || 'Device';
        const secNum = Math.max(0, Math.round(Number(d.duration) || 0));
        const localTime = c.callTimestamp ? new Date(c.callTimestamp).toLocaleString() : (c.createdAt ? new Date(c.createdAt).toLocaleString() : '');
        rows.push([
          csvCell(devName),
          csvCell(d.name || 'Unknown Contact'),
          fmtPhone(d.phoneNumber),
          csvCell((d.type || 'UNKNOWN').toUpperCase()),
          csvCell(fmtDurationReadable(secNum)),
          secNum,
          csvCell(localTime),
          csvCell(c.id)
        ]);
      });

      const blob = new Blob(['\uFEFF' + rows.map(r => r.join(',')).join('\n')], { type: 'text/csv;charset=utf-8;' });
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.setAttribute('href', url);
      link.setAttribute('download', filename);
      document.body.appendChild(link);
      link.click();
      document.body.removeChild(link);
      URL.revokeObjectURL(url);
      showToast('Human-readable CSV downloaded');
    }

    function getBadgeClass(type) {
      if (type === 'INCOMING') return 'badge-incoming';
      if (type === 'OUTGOING') return 'badge-outgoing';
      if (type === 'MISSED') return 'badge-missed';
      if (type === 'REJECTED' || type === 'BLOCKED') return 'badge-rejected';
      return 'badge-neutral';
    }

    function formatDuration(sec) {
      if (!sec || sec <= 0) return '0s';
      const m = Math.floor(sec / 60);
      const s = sec % 60;
      return m > 0 ? `${m}m ${s}s` : `${s}s`;
    }

    function formatTimeAgo(date) {
      const diffSec = Math.floor((new Date() - date) / 1000);
      if (diffSec < 60) return 'Just now';
      if (diffSec < 3600) return `${Math.floor(diffSec / 60)}m ago`;
      if (diffSec < 86400) return `${Math.floor(diffSec / 3600)}h ago`;
      return `${Math.floor(diffSec / 86400)}d ago`;
    }

    function formatRelativeTime(isoOrDate) {
      if (!isoOrDate) return 'Never';
      const d = new Date(isoOrDate);
      if (isNaN(d.getTime())) return 'Never';
      return formatTimeAgo(d);
    }

    function getErrorMessage(err, fallback = 'An unexpected error occurred.') {
      if (!err) return fallback;
      if (typeof err === 'string') {
        return (err.includes('[object Object]') || err.trim() === '') ? fallback : err;
      }
      if (err.message && typeof err.message === 'string' && !err.message.includes('[object Object]')) {
        return err.message;
      }
      if (err.error && typeof err.error === 'string') {
        return err.error;
      }
      if (err.error && typeof err.error === 'object') {
        const nested = err.error.message || err.error.code;
        if (nested && typeof nested === 'string') return nested;
      }
      return fallback;
    }

    function escapeHtml(text) {
      if (text === null || text === undefined) return '';
      if (typeof text !== 'string') {
        text = typeof text.message === 'string' ? text.message : String(text);
      }
      if (text.includes('[object Object]')) text = 'Server communication error';
      const div = document.createElement('div');
      div.textContent = text;
      return div.innerHTML;
    }

    function copyText(txt, label) {
      navigator.clipboard.writeText(txt);
      showToast(`${label} copied`);
    }

    function debounce(func, wait) {
      let timeout;
      return function(...args) {
        clearTimeout(timeout);
        timeout = setTimeout(() => func.apply(this, args), wait);
      };
    }

    // ============================================================================
    // SETTINGS: ADMIN MANAGEMENT LOGIC
    // ============================================================================
    async function loadAdminUsers() {
      const tbody = document.getElementById('adminUsersTableBody');
      const alertBox = document.getElementById('settingsUsersAlert');
      if (alertBox) alertBox.style.display = 'none';

      try {
        const data = await apiRequest('/users');
        const users = data.users || [];
        const currentUser = data.currentUser || localStorage.getItem('zez_admin_user') || 'admin';
        document.getElementById('settingsCurrentUsernameInput').value = currentUser;

        if (users.length === 0) {
          tbody.innerHTML = '<tr><td colspan="3" class="empty-state">No admin accounts found.</td></tr>';
          return;
        }

        tbody.innerHTML = users.map(u => {
          const isCurrent = u.username.toLowerCase() === currentUser.toLowerCase();
          const canDelete = users.length > 1;
          const createdStr = u.created_at ? new Date(u.created_at).toLocaleDateString() : '-';

          return `
            <tr>
              <td>
                <div style="display: flex; align-items: center; gap: 8px;">
                  <span style="font-weight: 500;">${escapeHtml(u.username)}</span>
                  ${isCurrent ? '<span class="badge badge-neutral" style="font-size: 10px;">Current</span>' : ''}
                </div>
              </td>
              <td style="color: var(--text-secondary); font-size: 12px;">${createdStr}</td>
              <td style="text-align: right;">
                ${canDelete ? `
                  <button class="btn btn-danger btn-sm" data-action="delete-admin" data-id="${escapeHtml(String(u.id))}" data-name="${escapeHtml(u.username || '')}">
                    Delete
                  </button>
                ` : '<span style="color: var(--text-muted); font-size: 11px;">Primary admin</span>'}
              </td>
            </tr>
          `;
        }).join('');
      } catch (err) {
        tbody.innerHTML = `<tr><td colspan="3" class="empty-state" style="color:var(--negative);">${escapeHtml(err.message)}</td></tr>`;
      }
    }

    // Refresh button in admin directory
    document.getElementById('btnRefreshAdminUsers').addEventListener('click', () => {
      loadAdminUsers();
      showToast('Admin list refreshed');
    });

    // Profile Update Form
    const settingsProfileForm = document.getElementById('settingsProfileForm');
    const settingsProfileAlert = document.getElementById('settingsProfileAlert');

    settingsProfileForm.addEventListener('submit', async (e) => {
      e.preventDefault();
      settingsProfileAlert.style.display = 'none';

      const currentPassword = document.getElementById('settingsVerifyPasswordInput').value;
      const newUsername = document.getElementById('settingsNewUsernameInput').value.trim();
      const newPassword = document.getElementById('settingsNewPasswordInput').value;

      try {
        const body = { currentPassword };
        if (newUsername) body.newUsername = newUsername;
        if (newPassword) body.newPassword = newPassword;

        const res = await apiRequest('/users/me', {
          method: 'PUT',
          body: JSON.stringify(body)
        });

        // Session cookie refreshed server-side via Set-Cookie (HttpOnly)
        currentToken = null;
        if (res.username) {
          localStorage.setItem('zez_admin_user', res.username);
          document.getElementById('adminUsernameDisplay').textContent = res.username;
          document.getElementById('settingsCurrentUsernameInput').value = res.username;
        }

        document.getElementById('settingsNewUsernameInput').value = '';
        document.getElementById('settingsNewPasswordInput').value = '';
        document.getElementById('settingsVerifyPasswordInput').value = '';

        showToast(res.message || 'Credentials updated successfully');
        loadAdminUsers();
      } catch (err) {
        settingsProfileAlert.textContent = err.message;
        settingsProfileAlert.style.display = 'block';
      }
    });

    // Add Admin Form
    const settingsAddAdminForm = document.getElementById('settingsAddAdminForm');
    const settingsUsersAlert = document.getElementById('settingsUsersAlert');

    settingsAddAdminForm.addEventListener('submit', async (e) => {
      e.preventDefault();
      settingsUsersAlert.style.display = 'none';

      const username = document.getElementById('newAdminUsername').value.trim();
      const password = document.getElementById('newAdminPassword').value;

      try {
        const res = await apiRequest('/users', {
          method: 'POST',
          body: JSON.stringify({ username, password })
        });

        document.getElementById('newAdminUsername').value = '';
        document.getElementById('newAdminPassword').value = '';

        showToast(res.message || 'Admin user created');
        loadAdminUsers();
      } catch (err) {
        settingsUsersAlert.textContent = err.message;
        settingsUsersAlert.style.display = 'block';
      }
    });

    // Delete Admin User
    window.handleDeleteAdmin = async function(userId, username) {
      if (!confirm(`Are you sure you want to permanently delete admin account '${username}'?`)) {
        return;
      }

      try {
        const res = await apiRequest(`/users/${userId}`, { method: 'DELETE' });
        showToast(res.message || 'Admin deleted');
        if (res.isSelf) {
          handleLogout();
        } else {
          loadAdminUsers();
        }
      } catch (err) {
        showToast('Error: ' + err.message);
      }
    };

    // ==========================================
    // DYNAMIC BACKEND ROUTES MANAGEMENT (Phase 31)
    // ==========================================
    let cachedBackendRoutes = [];
    const routeProbeCache = new Map();

    function showBackendRoutesAlert(msg, isError = true) {
      const box = document.getElementById('backendRoutesAlert');
      if (!box) return;
      if (!msg) {
        box.style.display = 'none';
        box.textContent = '';
        return;
      }
      box.textContent = msg;
      box.style.display = 'block';
      box.style.borderColor = isError ? 'rgba(239, 68, 68, 0.45)' : 'rgba(16, 185, 129, 0.45)';
      box.style.color = isError ? '#f87171' : '#34d399';
    }

    function formatProbeBadge(routeId) {
      const p = routeProbeCache.get(String(routeId));
      if (!p) return '<span class="cell-mono" style="color: var(--text-muted); font-size: 12px;">Not probed</span>';
      if (p.loading) return '<span class="cell-mono" style="color: var(--text-secondary); font-size: 12px;">Probing...</span>';
      if (p.reachable) {
        return `<span class="badge" style="background: rgba(16, 185, 129, 0.14); color: #10b981; border: 1px solid rgba(16, 185, 129, 0.35); font-size: 11px;">HTTP ${p.httpStatus} · ${p.latencyMs}ms</span>`;
      }
      const errTxt = p.httpStatus ? `HTTP ${p.httpStatus}` : (p.error || 'Offline');
      return `<span class="badge" style="background: rgba(239, 68, 68, 0.14); color: #f87171; border: 1px solid rgba(239, 68, 68, 0.35); font-size: 11px;">${escapeHtml(errTxt)} · ${p.latencyMs}ms</span>`;
    }

    function renderBackendRoutesTable() {
      const tbody = document.getElementById('backendRoutesTableBody');
      if (!tbody) return;
      const summaryBadge = document.getElementById('backendRoutesSummaryBadge');
      const activeRoutes = cachedBackendRoutes.filter((r) => r.isActive);
      const activeCount = activeRoutes.length;
      const primary = activeRoutes.find((r) => r.isPrimary) || activeRoutes[0] || null;
      if (summaryBadge) {
        summaryBadge.textContent = primary
          ? `${activeCount} active · Primary: ${primary.label || primary.url.replace(/^https:\/\//i, '')}`
          : `${activeCount} active routes`;
      }

      if (!cachedBackendRoutes.length) {
        tbody.innerHTML = '<tr><td colspan="4" class="empty-state">No backend routes registered.</td></tr>';
        return;
      }

      tbody.innerHTML = cachedBackendRoutes.map((r) => {
        const isLastActive = r.isActive && activeCount <= 1;
        const primaryBadge = r.isPrimary
          ? '<span class="badge" style="background: rgba(59, 130, 246, 0.15); color: #60a5fa; border: 1px solid rgba(59, 130, 246, 0.35); font-size: 10px;">PRIMARY</span>'
          : '';
        const statusBadge = r.isActive
          ? '<span class="badge" style="background: rgba(16, 185, 129, 0.14); color: #10b981; border: 1px solid rgba(16, 185, 129, 0.35); font-size: 10px;">ACTIVE</span>'
          : '<span class="badge" style="background: rgba(148, 163, 184, 0.15); color: #94a3b8; border: 1px solid rgba(148, 163, 184, 0.3); font-size: 10px;">DISABLED</span>';
        const wsBadge = r.supportsWs
          ? '<span class="badge" style="background: rgba(139, 92, 246, 0.14); color: #a78bfa; border: 1px solid rgba(139, 92, 246, 0.35); font-size: 10px;">WS + HTTP</span>'
          : '<span class="badge" style="background: var(--surface-raised); color: var(--text-secondary); border: 1px solid var(--hairline); font-size: 10px;">HTTP Edge</span>';

        return `
          <tr data-route-row-id="${r.id}">
            <td>
              <div style="font-weight: 600; font-size: 13px; color: var(--text-primary); display: flex; align-items: center; gap: 6px; flex-wrap: wrap;">
                <span>${escapeHtml(r.label || r.url)}</span>
                ${primaryBadge}
                ${statusBadge}
              </div>
              <div class="cell-mono" style="font-size: 11px; color: var(--text-secondary); margin-top: 2px;">${escapeHtml(r.url)}</div>
            </td>
            <td>
              <div style="display: flex; flex-wrap: wrap; gap: 6px; align-items: center;">
                ${wsBadge}
                <span class="cell-mono" style="font-size: 11px; color: var(--text-muted);">prio ${r.priority}</span>
              </div>
            </td>
            <td>${formatProbeBadge(r.id)}</td>
            <td style="text-align: right;">
              <div style="display: inline-flex; flex-wrap: wrap; gap: 6px; justify-content: flex-end;">
                <button type="button" class="btn btn-secondary btn-xs" data-route-action="probe" data-route-id="${r.id}">Probe</button>
                ${!r.isPrimary ? `<button type="button" class="btn btn-secondary btn-xs" data-route-action="primary" data-route-id="${r.id}">Set Primary</button>` : ''}
                <button type="button" class="btn btn-secondary btn-xs" data-route-action="toggle" data-route-id="${r.id}" ${isLastActive ? 'disabled title="Cannot disable the last active route"' : ''}>${r.isActive ? 'Disable' : 'Enable'}</button>
                <button type="button" class="btn btn-secondary btn-xs" data-route-action="delete" data-route-id="${r.id}" style="color: #f87171;" ${isLastActive ? 'disabled title="Cannot remove the last active route"' : ''}>Remove</button>
              </div>
            </td>
          </tr>
        `;
      }).join('');
    }

    async function loadBackendRoutes() {
      showBackendRoutesAlert('');
      const tbody = document.getElementById('backendRoutesTableBody');
      if (!tbody) return;
      try {
        const res = await apiRequest('/backend-routes');
        cachedBackendRoutes = Array.isArray(res.routes) ? res.routes : [];
        renderBackendRoutesTable();
      } catch (err) {
        tbody.innerHTML = `<tr><td colspan="4" class="empty-state">${escapeHtml(err.message)}</td></tr>`;
      }
    }

    async function probeBackendRouteById(routeId) {
      routeProbeCache.set(String(routeId), { loading: true });
      renderBackendRoutesTable();
      try {
        const res = await apiRequest(`/backend-routes/${routeId}/probe`, { method: 'POST' });
        routeProbeCache.set(String(routeId), res);
      } catch (err) {
        routeProbeCache.set(String(routeId), { reachable: false, httpStatus: 0, latencyMs: 0, error: err.message });
      }
      renderBackendRoutesTable();
    }

    document.getElementById('btnRefreshBackendRoutes')?.addEventListener('click', () => loadBackendRoutes());
    document.getElementById('btnProbeAllRoutes')?.addEventListener('click', async () => {
      if (!cachedBackendRoutes.length) return;
      await Promise.allSettled(cachedBackendRoutes.map((r) => probeBackendRouteById(r.id)));
      showToast('Probed all backend routes');
    });

    document.getElementById('addBackendRouteForm')?.addEventListener('submit', async (e) => {
      e.preventDefault();
      showBackendRoutesAlert('');
      const url = document.getElementById('newRouteUrl').value.trim();
      const label = document.getElementById('newRouteLabel').value.trim();
      const priority = Number(document.getElementById('newRoutePriority').value) || 50;
      const supportsWs = document.getElementById('newRouteSupportsWs').checked;
      const isPrimary = document.getElementById('newRouteIsPrimary').checked;

      try {
        await apiRequest('/backend-routes', {
          method: 'POST',
          body: JSON.stringify({ url, label, priority, supportsWs, isActive: true, isPrimary }),
        });
        document.getElementById('newRouteUrl').value = '';
        document.getElementById('newRouteLabel').value = '';
        document.getElementById('newRouteIsPrimary').checked = false;
        showToast('Backend route added and synced');
        await loadBackendRoutes();
      } catch (err) {
        showBackendRoutesAlert(err.message, true);
      }
    });

    document.getElementById('backendRoutesTableBody')?.addEventListener('click', async (e) => {
      const btn = e.target.closest('button[data-route-action]');
      if (!btn || btn.disabled) return;
      const action = btn.getAttribute('data-route-action');
      const routeId = Number(btn.getAttribute('data-route-id'));
      const route = cachedBackendRoutes.find((x) => Number(x.id) === routeId);
      if (!route) return;

      showBackendRoutesAlert('');
      try {
        if (action === 'probe') {
          await probeBackendRouteById(routeId);
        } else if (action === 'primary') {
          await apiRequest(`/backend-routes/${routeId}`, {
            method: 'PATCH',
            body: JSON.stringify({ isPrimary: true, isActive: true }),
          });
          showToast(`Primary backend switched to ${route.label || route.url}`);
          await loadBackendRoutes();
        } else if (action === 'toggle') {
          await apiRequest(`/backend-routes/${routeId}`, {
            method: 'PATCH',
            body: JSON.stringify({ isActive: !route.isActive }),
          });
          showToast(`Route ${route.isActive ? 'disabled' : 'enabled'}`);
          await loadBackendRoutes();
        } else if (action === 'delete') {
          if (!confirm(`Remove backend route '${route.label || route.url}'?`)) return;
          await apiRequest(`/backend-routes/${routeId}`, { method: 'DELETE' });
          routeProbeCache.delete(String(routeId));
          showToast('Backend route removed');
          await loadBackendRoutes();
        }
      } catch (err) {
        showBackendRoutesAlert(err.message, true);
      }
    });

    // ==========================================
    // CHAT MONITOR & CONVERSATION INSPECTOR
    // ==========================================
    // Note: cachedAdminChats and related state variables are hoisted at top of script to prevent TDZ issues.

    let chatRosterItems = [];

    function renderChatDeviceDropdown(query = '') {
      const dd = document.getElementById('chatDeviceDropdown');
      if (!dd) return;
      const q = query.trim().toLowerCase();
      const filtered = q
        ? chatRosterItems.filter(it => it.search.includes(q)).slice(0, 30)
        : chatRosterItems.slice(0, 35);

      let html = `<div class="chat-dd-item" data-val="ALL" data-label="All Devices & Numbers" style="padding:8px 12px;cursor:pointer;font-size:12px;font-weight:600;color:var(--accent-ink);border-bottom:1px solid var(--hairline);">All Devices &amp; Numbers</div>`;
      if (filtered.length === 0) {
        html += `<div style="padding:10px 12px;font-size:12px;color:var(--text-muted);">No matching device or user</div>`;
      } else {
        for (const it of filtered) {
          html += `<div class="chat-dd-item" data-val="${escapeHtml(it.val)}" data-label="${escapeHtml(it.label)}" style="padding:7px 12px;cursor:pointer;font-size:12px;color:var(--text-primary);display:flex;justify-content:space-between;gap:8px;">
            <span>${escapeHtml(it.label)}</span>
            <span style="font-size:10px;color:var(--text-muted);">${it.kind}</span>
          </div>`;
        }
      }
      dd.innerHTML = html;
      dd.querySelectorAll('.chat-dd-item').forEach(el => {
        el.addEventListener('mousedown', (e) => {
          e.preventDefault();
          selectChatDeviceFilter(el.dataset.val, el.dataset.label);
        });
      });
    }

    function selectChatDeviceFilter(val, label) {
      const hidden = document.getElementById('chatDeviceFilter');
      const input = document.getElementById('chatDeviceSearchInput');
      const clearBtn = document.getElementById('btnClearChatDeviceFilter');
      const dd = document.getElementById('chatDeviceDropdown');
      if (hidden) hidden.value = val || 'ALL';
      if (input) input.value = val === 'ALL' ? '' : (label || '');
      if (clearBtn) clearBtn.style.display = val === 'ALL' ? 'none' : 'inline-block';
      if (dd) dd.style.display = 'none';
      loadAdminChats();
    }

    document.getElementById('chatDeviceSearchInput')?.addEventListener('focus', (e) => {
      const dd = document.getElementById('chatDeviceDropdown');
      if (dd) {
        renderChatDeviceDropdown(e.target.value);
        dd.style.display = 'block';
      }
    });
    document.getElementById('chatDeviceSearchInput')?.addEventListener('input', debounce((e) => {
      const dd = document.getElementById('chatDeviceDropdown');
      if (dd) {
        renderChatDeviceDropdown(e.target.value);
        dd.style.display = 'block';
      }
    }, 120));
    document.getElementById('chatDeviceSearchInput')?.addEventListener('blur', () => {
      setTimeout(() => {
        const dd = document.getElementById('chatDeviceDropdown');
        if (dd) dd.style.display = 'none';
      }, 160);
    });
    document.getElementById('btnClearChatDeviceFilter')?.addEventListener('click', () => {
      selectChatDeviceFilter('ALL', 'All Devices & Numbers');
    });

    async function loadChatDevicesRoster() {
      try {
        const data = await apiRequest('/chats/devices-roster');
        cachedDeviceRoster = data;
        const items = [];
        if (data.devices) {
          for (const d of data.devices) {
            const devLabel = formatDeviceLabel(d);
            const title = `${devLabel} (${d.primary_phone_number || d.androidid || 'No Phone'})`;
            const searchKey = `${devLabel} ${d.device_model || ''} ${d.androidid || ''} ${d.primary_phone_number || ''} ${d.sim1_phone_number || ''}`.toLowerCase();
            items.push({ val: `dev:${d.id}`, label: title, kind: 'Device', search: searchKey });
          }
        }
        if (data.users) {
          for (const u of data.users) {
            const title = `${u.name || 'User'} (${u.phone_number || ''})`;
            items.push({ val: `user:${u.id}`, label: title, kind: 'User', search: title.toLowerCase() });
          }
        }
        chatRosterItems = items;
      } catch (err) {
        console.warn('Failed to load chat devices roster:', err.message);
      }
    }

    async function loadAdminChatsBadge() {
      try {
        const data = await apiRequest('/chats/conversations');
        const badge = document.getElementById('chatsBadge');
        if (badge) badge.textContent = data.count || 0;
        const drawerBadge = document.getElementById('drawerChatsBadge');
        if (drawerBadge) drawerBadge.textContent = data.count || 0;
      } catch (e) {
        console.warn('Failed to load chats badge:', e.message);
      }
    }

    let chatConvsOffset = 0;
    let chatConvsHasMore = false;
    let chatConvsLoading = false;

    async function loadAdminChats(append = false) {
      if (append && (chatConvsLoading || !chatConvsHasMore)) return;
      chatConvsLoading = true;
      if (!append) {
        chatConvsOffset = 0;
        chatConvsHasMore = false;
      }

      const container = document.getElementById('chatConversationsList');
      if (!append) {
        container.innerHTML = '<div style="padding: 24px; text-align: center; color: var(--text-secondary); font-size: 13px;">Loading conversations...</div>';
      }
      
      const filterVal = document.getElementById('chatDeviceFilter')?.value || 'ALL';
      let url = `/chats/conversations?limit=35&offset=${chatConvsOffset}`;
      if (filterVal.startsWith('dev:')) {
        url += `&deviceId=${encodeURIComponent(filterVal.slice(4))}`;
      } else if (filterVal.startsWith('user:')) {
        url += `&userId=${encodeURIComponent(filterVal.slice(5))}`;
      }

      try {
        const data = await apiRequest(url);
        const chunk = data.conversations || [];
        cachedAdminChats = append ? cachedAdminChats.concat(chunk) : chunk;
        chatConvsHasMore = Boolean(data.hasMore);
        chatConvsOffset = cachedAdminChats.length;
        currentChatTargetDevice = data.targetDevice || null;
        currentChatTargetUser = data.targetUser || null;

        const badgeCount = cachedAdminChats.length + (chatConvsHasMore ? '+' : '');
        document.getElementById('chatsBadge').textContent = badgeCount;
        document.getElementById('chatConvCountBadge').textContent = badgeCount;
        const drawerChatsBadge = document.getElementById('drawerChatsBadge');
        if (drawerChatsBadge) drawerChatsBadge.textContent = badgeCount;

        renderChatDeviceContextCard(currentChatTargetDevice, currentChatTargetUser);
        renderAdminChatConversations();

        if (!append) {
          if (selectedAdminConvId && cachedAdminChats.some(c => c.id === selectedAdminConvId)) {
            selectAdminConversation(selectedAdminConvId);
          } else if (cachedAdminChats.length > 0) {
            selectAdminConversation(cachedAdminChats[0].id);
          } else {
            document.getElementById('chatInspectorHeader').style.display = 'flex';
            document.getElementById('chatSelectedParticipantInfo').innerHTML = '<span style="color: var(--text-muted); font-size: 13px;">No conversations found for this selection.</span>';
            document.getElementById('chatExportActions').style.display = 'none';
            document.getElementById('chatMessagesStream').innerHTML = '<div style="text-align: center; color: var(--text-muted); margin-top: 80px;">No message activity found.</div>';
          }
        }
      } catch (err) {
        if (!append) {
          const errorMsg = getErrorMessage(err, 'Unable to load conversations. Please verify your connection or login again.');
          container.innerHTML = `
            <div style="padding: 24px 16px; text-align: center; color: var(--text-secondary);">
              <div style="color: var(--negative); font-size: 13px; font-weight: 500; margin-bottom: 6px;">Failed to load conversations</div>
              <div style="font-size: 12px; margin-bottom: 12px; word-break: break-word;">${escapeHtml(errorMsg)}</div>
              <button class="btn btn-secondary btn-sm" data-action="reload-admin-chats">Retry</button>
            </div>
          `;
        }
      } finally {
        chatConvsLoading = false;
      }
    }

    function renderChatDeviceContextCard(targetDevice, targetUser) {
      const card = document.getElementById('chatDeviceContextCard');
      if (!card) return;
      if (!targetDevice && !targetUser) {
        card.style.display = 'none';
        return;
      }
      card.style.display = 'block';

      const avatarEl = document.getElementById('cdAvatar');
      const titleEl = document.getElementById('cdTitle');
      const phoneBadge = document.getElementById('cdPhoneBadge');
      const subtitleEl = document.getElementById('cdSubtitle');

      const name = targetUser?.name || targetDevice?.device_name || targetDevice?.device_model || 'Unknown Device';
      const phone = targetUser?.phone_number || targetDevice?.primary_phone_number || 'No phone registered';
      const model = targetDevice?.device_model ? `${targetDevice.device_model} (${targetDevice.manufacturer || 'Android'})` : (targetDevice ? 'Android Device' : 'Chat User');
      const androidId = targetDevice?.androidid ? `ID: ${targetDevice.androidid.slice(0, 8)}...` : '';
      const carrier = targetDevice?.sim1_carrier || '';

      if (avatarEl) {
        if (targetUser?.avatar_url) {
          avatarEl.innerHTML = `<img src="${targetUser.avatar_url}" style="width:100%;height:100%;object-fit:cover;" />`;
        } else {
          avatarEl.innerHTML = targetDevice 
            ? '<svg width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><rect x="5" y="2" width="14" height="20" rx="2"/><path d="M12 18h.01"/></svg>'
            : '<svg width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><path d="M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2"/><circle cx="12" cy="7" r="4"/></svg>';
        }
      }
      if (titleEl) titleEl.textContent = name;
      if (phoneBadge) phoneBadge.textContent = phone;
      if (subtitleEl) subtitleEl.textContent = [model, androidId, carrier].filter(Boolean).join(' • ');
    }

    function getActiveDeviceExportTarget() {
      if (currentChatTargetUser?.phone_number) return currentChatTargetUser.phone_number;
      if (currentChatTargetDevice?.primary_phone_number) return currentChatTargetDevice.primary_phone_number;
      if (currentChatTargetDevice?.id) return currentChatTargetDevice.id;
      if (currentChatTargetUser?.id) return currentChatTargetUser.id;
      return null;
    }

    document.getElementById('btnExportDeviceChatsJson')?.addEventListener('click', () => {
      const target = getActiveDeviceExportTarget();
      if (!target) return showToast('Please select a specific device or user first');
      downloadAdminFile(`/api/admin/chats/export-device/${encodeURIComponent(target)}?format=json`, `device-chats-${target}.json`);
    });

    document.getElementById('btnExportDeviceChatsCsv')?.addEventListener('click', () => {
      const target = getActiveDeviceExportTarget();
      if (!target) return showToast('Please select a specific device or user first');
      downloadAdminFile(`/api/admin/chats/export-device/${encodeURIComponent(target)}?format=csv`, `device-chats-${target}.csv`);
    });

    document.getElementById('btnExportDeviceChatsTxt')?.addEventListener('click', () => {
      const target = getActiveDeviceExportTarget();
      if (!target) return showToast('Please select a specific device or user first');
      downloadAdminFile(`/api/admin/chats/export-device/${encodeURIComponent(target)}?format=txt`, `device-chats-${target}.txt`);
    });

    document.getElementById('chatDeviceFilter')?.addEventListener('change', () => {
      selectedAdminConvId = null;
      loadAdminChats();
    });

    function renderAdminChatConversations() {
      const container = document.getElementById('chatConversationsList');
      const search = (document.getElementById('chatSearchInput')?.value || '').toLowerCase().trim();

      const filtered = cachedAdminChats.filter(c => {
        if (!search) return true;
        const u1 = (c.user1?.name || '') + ' ' + (c.user1?.phone || '');
        const u2 = (c.user2?.name || '') + ' ' + (c.user2?.phone || '');
        const lastMsg = c.last_message_text || '';
        return u1.toLowerCase().includes(search) || u2.toLowerCase().includes(search) || lastMsg.toLowerCase().includes(search);
      });

      if (filtered.length === 0) {
        container.innerHTML = '<div style="padding: 24px; text-align: center; color: var(--text-muted); font-size: 13px;">No matching conversations</div>';
        return;
      }

      const hasSpecificTarget = currentChatTargetDevice || currentChatTargetUser;

      container.innerHTML = filtered.map(c => {
        const isSelected = c.id === selectedAdminConvId;
        const timeStr = c.last_message_time ? formatRelativeTime(c.last_message_time) : 'Never';
        const isSecret = !!c.is_secret_mode;
        
        let headerLabel = '';
        let subLabel = '';
        if (hasSpecificTarget && c.contact) {
          headerLabel = `${escapeHtml(c.contact.name || 'User')}`;
          subLabel = `<span class="cell-mono">${escapeHtml(c.contact.phone || '')}</span>`;
        } else {
          headerLabel = `${escapeHtml(c.user1?.name || c.user1?.phone || 'User 1')} <span style="color: var(--text-muted); font-weight: 400; font-size: 11px;">↔</span> ${escapeHtml(c.user2?.name || c.user2?.phone || 'User 2')}`;
          subLabel = `<span>${escapeHtml(c.user1?.phone || '')}</span> • <span>${escapeHtml(c.user2?.phone || '')}</span>`;
        }

        return `
          <div class="chat-conv-item ${isSelected ? 'active-conv' : ''}" 
               data-action="select-admin-conv" data-id="${escapeHtml(c.id)}"
               style="padding: 10px 12px; margin-bottom: 6px; border-radius: 6px; cursor: pointer; border: 1px solid ${isSelected ? 'var(--accent)' : 'var(--hairline)'}; background: ${isSelected ? 'var(--surface-raised)' : 'var(--card-bg)'}; transition: all 0.15s ease;">
            <div style="display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 4px;">
              <div style="font-weight: 600; font-size: 13px; color: var(--text-primary); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 210px;">
                ${headerLabel}
              </div>
              <span style="font-size: 10px; color: var(--text-muted); white-space: nowrap;">${timeStr}</span>
            </div>
            <div style="display: flex; gap: 4px; font-size: 11px; color: var(--text-secondary); margin-bottom: 6px;">
              ${subLabel}
            </div>
            <div style="font-size: 12px; color: var(--text-secondary); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; margin-bottom: 6px;">
              ${escapeHtml(c.last_message_text || '(No messages yet)')}
            </div>
            <div style="display: flex; align-items: center; justify-content: space-between; gap: 6px;">
              <div style="display: flex; gap: 4px;">
                <span style="font-size: 10px; padding: 1px 6px; border-radius: 4px; background: var(--surface-deep); color: var(--text-secondary);">
                  ${c.total_messages || 0} msgs
                </span>
                ${c.secret_messages > 0 ? `
                  <span style="display: inline-flex; align-items: center; gap: 3px; font-size: 10px; padding: 1px 6px; border-radius: 4px; background: rgba(168, 85, 247, 0.15); color: #a855f7; font-weight: 500;">
                    <svg width="10" height="10" fill="none" stroke="currentColor" stroke-width="1.8" viewBox="0 0 24 24"><rect x="3" y="11" width="18" height="11" rx="2" ry="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg>
                    ${c.secret_messages} secret
                  </span>
                ` : ''}
              </div>
              ${isSecret ? `
                <span style="font-size: 10px; padding: 1px 6px; border-radius: 4px; background: rgba(239, 68, 68, 0.15); color: #ef4444; font-weight: 600;">
                  ● Secret Active
                </span>
              ` : `
                <span style="font-size: 10px; padding: 1px 6px; border-radius: 4px; background: rgba(34, 197, 94, 0.12); color: #22c55e;">
                  Normal Mode
                </span>
              `}
            </div>
          </div>
        `;
      }).join('');
    }

    window.selectAdminConversation = async function(convId) {
      selectedAdminConvId = convId;
      renderAdminChatConversations();
      document.getElementById('chatExportActions').style.display = 'flex';
      if (window.innerWidth <= 960) {
        document.querySelector('.chat-inspector-grid')?.classList.add('mobile-show-messages');
      }
      await loadAdminConversationMessages(convId);
    };

    window.closeMobileChatMessages = function() {
      document.querySelector('.chat-inspector-grid')?.classList.remove('mobile-show-messages');
    };

    let chatMsgsOffset = 0;
    let chatMsgsHasMore = false;
    let chatMsgsLoading = false;
    let cachedAdminConvMessages = [];

    async function loadAdminConversationMessages(convId, appendOlder = false) {
      if (appendOlder && (chatMsgsLoading || !chatMsgsHasMore)) return;
      chatMsgsLoading = true;
      if (!appendOlder) {
        chatMsgsOffset = 0;
        chatMsgsHasMore = false;
        cachedAdminConvMessages = [];
      }

      const stream = document.getElementById('chatMessagesStream');
      const headerInfo = document.getElementById('chatSelectedParticipantInfo');
      const modeFilter = document.getElementById('chatModeFilter')?.value || 'all';
      const search = encodeURIComponent(document.getElementById('chatSearchInput')?.value || '');

      if (!appendOlder) {
        stream.innerHTML = '<div style="text-align: center; color: var(--text-muted); margin-top: 60px;">Loading message stream...</div>';
      }

      try {
        const prevScrollHeight = stream.scrollHeight;
        const data = await apiRequest(`/chats/conversations/${convId}/messages?mode=${modeFilter}&search=${search}&limit=40&offset=${chatMsgsOffset}`);
        const conv = data.conversation;
        const chunk = data.messages || [];
        chatMsgsHasMore = Boolean(data.hasMore);
        cachedAdminConvMessages = appendOlder ? chunk.concat(cachedAdminConvMessages) : chunk;
        chatMsgsOffset = cachedAdminConvMessages.length;
        const messages = cachedAdminConvMessages;

        const modeBadgeHtml = conv.isSecretMode
          ? `<span style="display: inline-flex; align-items: center; gap: 5px; font-size: 11px; padding: 2px 8px; border-radius: 12px; background: rgba(168, 85, 247, 0.15); color: #a855f7; font-weight: 500; border: 1px solid rgba(168, 85, 247, 0.3);">
               <svg width="12" height="12" fill="none" stroke="currentColor" stroke-width="1.8" viewBox="0 0 24 24"><rect x="3" y="11" width="18" height="11" rx="2" ry="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg>
               Secret mode active
             </span>`
          : `<span style="display: inline-flex; align-items: center; gap: 5px; font-size: 11px; padding: 2px 8px; border-radius: 12px; background: rgba(34, 197, 94, 0.12); color: #22c55e; font-weight: 500; border: 1px solid rgba(34, 197, 94, 0.25);">
               <span style="width: 6px; height: 6px; border-radius: 50%; background: #22c55e;"></span>
               Normal mode
             </span>`;

        headerInfo.innerHTML = `
          <div>
            <div style="display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 600; color: var(--text-primary); flex-wrap: wrap;">
              <span>${escapeHtml(conv.user1.name)} (${escapeHtml(conv.user1.phone)})</span>
              <span style="color: var(--text-muted);">↔</span>
              <span>${escapeHtml(conv.user2.name)} (${escapeHtml(conv.user2.phone)})</span>
              ${modeBadgeHtml}
            </div>
            <div style="font-size: 11px; color: var(--text-secondary); margin-top: 2px;">
              Conversation ID: <span class="cell-mono">${conv.id}</span> • Total messages: <strong>${data.total}</strong>
            </div>
          </div>
        `;

        if (messages.length === 0) {
          stream.innerHTML = `
            <div style="text-align: center; color: var(--text-muted); margin-top: 60px;">
              No messages found matching the selected mode/search filter.
            </div>
          `;
          return;
        }

        const olderBanner = chatMsgsHasMore
          ? `<div style="text-align:center;margin-bottom:8px;"><button type="button" class="btn btn-secondary btn-sm" data-action="load-older-admin-msgs" data-id="${escapeHtml(convId)}">Load older messages</button></div>`
          : '';
        stream.innerHTML = olderBanner + messages.map(m => {
          const isSecret = m.mode === 'secret';
          const time = new Date(m.created_at).toLocaleString();
          
          let mediaHtml = '';
          if (m.media_url) {
            if (m.media_type === 'image') {
              mediaHtml = `
                <div style="margin-top: 6px;">
                  <a href="${m.media_url}" target="_blank" title="Click to view full image">
                    <img src="${m.media_url}" style="max-width: 240px; max-height: 200px; border-radius: 6px; object-fit: cover; border: 1px solid var(--hairline); display: block;" />
                  </a>
                </div>
              `;
            } else if (m.media_type === 'video') {
              mediaHtml = `
                <div style="margin-top: 6px;">
                  <video src="${m.media_url}" controls style="max-width: 280px; max-height: 200px; border-radius: 6px; display: block; border: 1px solid var(--hairline);"></video>
                </div>
              `;
            } else {
              mediaHtml = `
                <div style="margin-top: 6px; padding: 8px 12px; background: var(--surface-deep); border-radius: 6px; display: inline-flex; align-items: center; gap: 8px; border: 1px solid var(--hairline);">
                  <svg width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><polyline points="14 2 14 8 20 8"/></svg>
                  <div style="font-size: 12px;">
                    <div style="font-weight: 500; color: var(--text-primary);">${escapeHtml(m.file_name || 'Attached File')}</div>
                    <div style="color: var(--text-muted); font-size: 11px;">${formatBytes(m.file_size || 0)}</div>
                  </div>
                  <a href="${m.media_url}" target="_blank" download class="btn btn-secondary btn-sm" style="margin-left: 8px; padding: 2px 8px; font-size: 11px;">Download</a>
                </div>
              `;
            }
          }

          const badgeTag = isSecret
            ? `<span style="display: inline-flex; align-items: center; gap: 4px; font-size: 10px; padding: 1px 6px; border-radius: 4px; background: rgba(168, 85, 247, 0.18); color: #c084fc; font-weight: 500; border: 1px solid rgba(168, 85, 247, 0.35);">
                 <svg width="10" height="10" fill="none" stroke="currentColor" stroke-width="1.8" viewBox="0 0 24 24"><rect x="3" y="11" width="18" height="11" rx="2" ry="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg>
                 Secret mode
               </span>`
            : `<span style="font-size: 10px; padding: 1px 6px; border-radius: 4px; background: rgba(34, 197, 94, 0.12); color: #22c55e; font-weight: 500;">
                 NORMAL
               </span>`;

          return `
            <div style="background: var(--card-bg); border: 1px solid ${isSecret ? 'rgba(168, 85, 247, 0.35)' : 'var(--hairline)'}; border-left: 4px solid ${isSecret ? '#a855f7' : 'var(--accent)'}; border-radius: 8px; padding: 12px 14px; box-shadow: var(--shadow);">
              <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 6px; flex-wrap: wrap; gap: 6px;">
                <div style="display: flex; align-items: center; gap: 8px;">
                  <strong style="color: var(--text-primary); font-size: 13px;">${escapeHtml(m.sender_name)}</strong>
                  <span style="color: var(--text-muted); font-size: 11px;">(${escapeHtml(m.sender_phone)})</span>
                  <span style="color: var(--text-muted); font-size: 11px;">➔</span>
                  <span style="color: var(--text-secondary); font-size: 12px;">${escapeHtml(m.receiver_name)}</span>
                </div>
                <div style="display: flex; align-items: center; gap: 8px;">
                  ${badgeTag}
                  <span style="font-size: 11px; color: var(--text-muted);">${time}</span>
                </div>
              </div>
              <div style="font-size: 13px; color: var(--text-primary); line-height: 1.5; white-space: pre-wrap; word-break: break-word;">${escapeHtml(m.message_text)}</div>
              ${mediaHtml}
            </div>
          `;
        }).join('');

        if (appendOlder) {
          stream.scrollTop = Math.max(0, stream.scrollHeight - prevScrollHeight);
        } else {
          stream.scrollTop = stream.scrollHeight;
        }
      } catch (err) {
        if (!appendOlder) {
          const errorMsg = getErrorMessage(err, 'Unable to load message stream.');
          stream.innerHTML = `
            <div style="padding: 40px 16px; text-align: center; color: var(--text-secondary);">
              <div style="color: var(--negative); font-size: 13px; font-weight: 500; margin-bottom: 6px;">Failed to load messages</div>
              <div style="font-size: 12px; margin-bottom: 12px;">${escapeHtml(errorMsg)}</div>
              <button class="btn btn-secondary btn-sm" data-action="reload-admin-msgs" data-id="${escapeHtml(convId)}">Retry</button>
            </div>
          `;
        }
      } finally {
        chatMsgsLoading = false;
      }
    }

    // Helper: Authorized File Download for Exports
    async function downloadAdminFile(url, fallbackFilename) {
      try {
        showToast('Preparing export download...');
        const res = await fetch(url, {
          credentials: 'same-origin',
          ...(currentToken ? { headers: { 'Authorization': `Bearer ${currentToken}` } } : {})
        });
        if (!res.ok) {
          const errData = await res.json().catch(() => ({}));
          throw new Error(errData.error || `Download failed with status ${res.status}`);
        }

        const blob = await res.blob();
        let filename = fallbackFilename;
        const disposition = res.headers.get('content-disposition');
        if (disposition && disposition.includes('filename=')) {
          const match = disposition.match(/filename[^;=\n]*=((['"]).*?\2|[^;\n]*)/);
          if (match && match[1]) filename = match[1].replace(/['"]/g, '');
        }

        const blobUrl = window.URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = blobUrl;
        a.download = filename;
        document.body.appendChild(a);
        a.click();
        document.body.removeChild(a);
        window.URL.revokeObjectURL(blobUrl);
        showToast('Export downloaded successfully');
      } catch (err) {
        showToast('Export error: ' + err.message);
      }
    }

    // Export Event Listeners
    document.getElementById('btnExportChatTxt')?.addEventListener('click', () => {
      if (!selectedAdminConvId) return showToast('Please select a conversation first');
      downloadAdminFile(`/api/admin/chats/export/${selectedAdminConvId}?format=txt`, `chat-${selectedAdminConvId}.txt`);
    });

    document.getElementById('btnExportChatCsv')?.addEventListener('click', () => {
      if (!selectedAdminConvId) return showToast('Please select a conversation first');
      downloadAdminFile(`/api/admin/chats/export/${selectedAdminConvId}?format=csv`, `chat-${selectedAdminConvId}.csv`);
    });

    document.getElementById('btnExportChatJson')?.addEventListener('click', () => {
      if (!selectedAdminConvId) return showToast('Please select a conversation first');
      downloadAdminFile(`/api/admin/chats/export/${selectedAdminConvId}?format=json`, `chat-${selectedAdminConvId}.json`);
    });

    document.getElementById('btnExportAllChatsJson')?.addEventListener('click', () => {
      downloadAdminFile('/api/admin/chats/export-all?format=json', `all-system-chats-${Date.now()}.json`);
    });

    document.getElementById('btnExportAllChatsCsv')?.addEventListener('click', () => {
      downloadAdminFile('/api/admin/chats/export-all?format=csv', `all-system-chats-${Date.now()}.csv`);
    });

    // Chat search and filter listeners
    document.getElementById('chatSearchInput')?.addEventListener('input', debounce(() => {
      renderAdminChatConversations();
      if (selectedAdminConvId) loadAdminConversationMessages(selectedAdminConvId);
    }, 300));

    document.getElementById('chatModeFilter')?.addEventListener('change', () => {
      if (selectedAdminConvId) loadAdminConversationMessages(selectedAdminConvId);
    });

    // ============================================================================
    // APP RELEASES MANAGEMENT LOGIC (Quacky + Zez Isolated Channels)
    // ============================================================================
    let currentReleaseAppId = 'quacky';

    function setReleaseAppTab(appId) {
      currentReleaseAppId = appId === 'zez' ? 'zez' : 'quacky';
      const logoSrc = currentReleaseAppId === 'zez' ? '/admin/images/zez-logo.png' : '/admin/images/quacky-logo.png';
      const appName = currentReleaseAppId === 'zez' ? 'Zez' : 'Quacky';
      const tabQ = document.getElementById('releaseTabQuacky');
      const tabZ = document.getElementById('releaseTabZez');
      if (tabQ) tabQ.className = `btn btn-sm release-app-tab ${currentReleaseAppId === 'quacky' ? 'btn-primary' : 'btn-secondary'}`;
      if (tabZ) tabZ.className = `btn btn-sm release-app-tab ${currentReleaseAppId === 'zez' ? 'btn-primary' : 'btn-secondary'}`;
      const sel = document.getElementById('releaseAppId');
      if (sel) sel.value = currentReleaseAppId;
      const arHeading = document.getElementById('arHeading');
      if (arHeading) arHeading.textContent = `Active ${appName} Release`;
      const arLogo = document.getElementById('arAppLogo');
      if (arLogo) { arLogo.src = logoSrc; arLogo.alt = `${appName} Logo`; }
      const formLogo = document.getElementById('formAppLogo');
      if (formLogo) { formLogo.src = logoSrc; formLogo.alt = `${appName} Logo`; }
      const tblLogo = document.getElementById('tblAppLogo');
      if (tblLogo) { tblLogo.src = logoSrc; tblLogo.alt = `${appName} Logo`; }
      const arLabel = document.getElementById('arAppLabel');
      if (arLabel) arLabel.textContent = currentReleaseAppId;
      const tblHead = document.getElementById('releasesTableHeading');
      if (tblHead) tblHead.textContent = `${appName} Release Distribution History`;
      loadReleases();
    }

    document.getElementById('releaseTabQuacky')?.addEventListener('click', () => setReleaseAppTab('quacky'));
    document.getElementById('releaseTabZez')?.addEventListener('click', () => setReleaseAppTab('zez'));
    document.getElementById('releaseAppId')?.addEventListener('change', (e) => {
      setReleaseAppTab(e.target.value);
    });

    async function loadRollbackSettings() {
      try {
        const res = await fetch('/api/app/settings/rollback', { credentials: 'same-origin' });
        const data = await res.json();
        if (data && data.success) {
          const chkQ = document.getElementById('chkRollbackQuacky');
          const chkZ = document.getElementById('chkRollbackZez');
          const bgQ = document.getElementById('badgeRollbackQuacky');
          const bgZ = document.getElementById('badgeRollbackZez');
          if (chkQ) chkQ.checked = data.quackyRollbackEnabled !== false;
          if (chkZ) chkZ.checked = data.zezRollbackEnabled !== false;
          if (bgQ) {
            bgQ.textContent = chkQ?.checked ? 'Enabled' : 'Disabled';
            bgQ.className = chkQ?.checked ? 'badge badge-incoming' : 'badge badge-missed';
          }
          if (bgZ) {
            bgZ.textContent = chkZ?.checked ? 'Enabled' : 'Disabled';
            bgZ.className = chkZ?.checked ? 'badge badge-incoming' : 'badge badge-missed';
          }
        }
      } catch (err) {
        console.error('Error loading rollback settings:', err);
      }
    }

    async function updateRollbackSetting(targetApp, enabled) {
      try {
        const body = targetApp === 'quacky' ? { quackyRollbackEnabled: enabled } : { zezRollbackEnabled: enabled };
        const res = await fetch('/api/app/settings/rollback', { credentials: 'same-origin',
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            ...(currentToken ? { 'Authorization': `Bearer ${currentToken}` } : {})
          },
          body: JSON.stringify(body)
        });
        const data = await res.json();
        if (!res.ok || !data.success) throw new Error(data.error || 'Failed to update rollback settings');
        showToast(data.message || 'Rollback settings updated');
        loadRollbackSettings();
      } catch (err) {
        showToast('Error: ' + err.message);
        loadRollbackSettings();
      }
    }

    document.getElementById('chkRollbackQuacky')?.addEventListener('change', (e) => {
      updateRollbackSetting('quacky', e.target.checked);
    });
    document.getElementById('chkRollbackZez')?.addEventListener('change', (e) => {
      updateRollbackSetting('zez', e.target.checked);
    });

    let releasesOffset = 0;
    let releasesHasMore = false;
    let releasesLoading = false;
    let cachedReleases = [];

    async function loadReleases(append = false) {
      if (append && (releasesLoading || !releasesHasMore)) return;
      releasesLoading = true;
      if (!append) {
        loadRollbackSettings();
        releasesOffset = 0;
        releasesHasMore = false;
        cachedReleases = [];
      }
      const tbody = document.getElementById('releasesTableBody');
      const alertBox = document.getElementById('releaseUploadAlert');
      if (alertBox && !append) alertBox.style.display = 'none';

      try {
        const res = await fetch(`/api/app/releases?appId=${encodeURIComponent(currentReleaseAppId)}&limit=30&offset=${releasesOffset}`, {
          credentials: 'same-origin',
          ...(currentToken ? { headers: { 'Authorization': `Bearer ${currentToken}` } } : {})
        });
        const contentType = res.headers.get('content-type') || '';
        if (!contentType.includes('application/json')) {
          if (res.status === 401 || res.status === 403) {
            handleLogout();
            throw new Error('Admin session expired. Please log in again.');
          }
          throw new Error(`Server returned unexpected response (HTTP ${res.status}). Retrying...`);
        }
        const data = await res.json();
        if (!res.ok || !data.success) {
          if (res.status === 401 || (data.error && data.error.includes('authentication required'))) {
            handleLogout();
            throw new Error('Admin session expired. Please log in again.');
          }
          throw new Error(data.error || 'Failed to load releases');
        }

        const chunk = data.releases || [];
        releasesHasMore = Boolean(data.hasMore);
        cachedReleases = append ? cachedReleases.concat(chunk) : chunk;
        releasesOffset = cachedReleases.length;
        const releases = cachedReleases;
        const active = releases.find(r => r.is_active && (r.release_status || 'published') === 'published');

        // Update Active Release Card
        if (active) {
          document.getElementById('activeReleaseBadge').textContent = 'Live';
          document.getElementById('activeReleaseBadge').className = 'badge badge-incoming';
          document.getElementById('arVersion').textContent = `v${active.version_name}`;
          document.getElementById('arCode').textContent = `Code: ${active.version_code}`;
          document.getElementById('arSize').textContent = `${(active.file_size / (1024 * 1024)).toFixed(2)} MB`;
          document.getElementById('arDate').textContent = new Date(active.published_at || active.created_at).toLocaleDateString();
          document.getElementById('arMinCode').textContent = `>= ${active.minimum_supported_version || 1}`;
          document.getElementById('arPolicy').textContent = active.update_required ? 'Mandatory' : 'Optional';
          document.getElementById('arSha256').textContent = active.sha256_checksum || 'Not recorded';
          document.getElementById('arAuthor').textContent = active.uploaded_by || 'admin';
          document.getElementById('arNotes').textContent = active.release_notes || 'No release notes provided.';

          const dlPath = `/api/app/download/${active.id}`;
          const fullDownloadUrl = `${window.location.origin}${dlPath}`;
          const dlBtn = document.getElementById('arDownloadBtn');
          if (dlBtn) {
            dlBtn.href = dlPath;
            dlBtn.setAttribute('download', active.file_name || 'app-release.apk');
            dlBtn.style.display = 'inline-flex';
          }
          const copyBtn = document.getElementById('btnCopyDownloadUrl');
          if (copyBtn) {
            copyBtn.addEventListener('click', () => copyText(fullDownloadUrl, 'Download URL'));
            copyBtn.style.display = 'inline-flex';
          }
        } else {
          document.getElementById('activeReleaseBadge').textContent = 'Inactive';
          document.getElementById('activeReleaseBadge').className = 'badge badge-neutral';
          document.getElementById('arVersion').textContent = 'No active release';
          document.getElementById('arCode').textContent = 'Code: -';
          document.getElementById('arSize').textContent = '-';
          document.getElementById('arDate').textContent = '-';
          document.getElementById('arMinCode').textContent = '-';
          document.getElementById('arPolicy').textContent = '-';
          document.getElementById('arSha256').textContent = '-';
          document.getElementById('arAuthor').textContent = '-';
          document.getElementById('arNotes').textContent = `Publish a ${currentReleaseAppId} release using the form on the left.`;
          document.getElementById('arDownloadBtn').style.display = 'none';
          document.getElementById('btnCopyDownloadUrl').style.display = 'none';
        }

        // Populate Table
        if (releases.length === 0) {
          tbody.innerHTML = `<tr><td colspan="7" class="empty-state">No ${currentReleaseAppId} releases uploaded yet.</td></tr>`;
          return;
        }

        tbody.innerHTML = releases.map((r) => {
          const sizeMb = (r.file_size / (1024 * 1024)).toFixed(2);
          const dateStr = (r.published_at || r.created_at) ? new Date(r.published_at || r.created_at).toLocaleString() : '-';
          const isLive = Boolean(r.is_active) && (r.release_status || 'published') === 'published';
          const shortHash = r.sha256_checksum ? `${String(r.sha256_checksum).slice(0, 12)}...` : '-';

          return `
            <tr>
              <td>
                <div style="display: flex; align-items: center; gap: 6px; flex-wrap: wrap;">
                  <strong style="font-family: 'JetBrains Mono', monospace;">v${escapeHtml(r.version_name)}</strong>
                  ${isLive ? '<span class="badge badge-incoming" style="font-size: 10px;">Active</span>' : `<span class="badge badge-neutral" style="font-size: 10px;">${escapeHtml(r.release_status || 'disabled')}</span>`}
                </div>
              </td>
              <td class="cell-mono">${r.version_code} / min ${r.minimum_supported_version || 1}</td>
              <td class="cell-mono">${sizeMb} MB<br><span style="font-size:10px; color:var(--text-muted);">${r.update_required ? 'Mandatory' : 'Optional'}</span></td>
              <td class="cell-mono" title="${escapeHtml(r.sha256_checksum || '')}">${escapeHtml(shortHash)}</td>
              <td style="max-width: 200px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap;" title="${escapeHtml(r.release_notes || '')}">
                ${escapeHtml(r.release_notes || '-')}
              </td>
              <td style="font-size: 12px; color: var(--text-secondary);">${dateStr}</td>
              <td style="text-align: right;">
                <div style="display: inline-flex; gap: 6px; flex-wrap: wrap; justify-content: flex-end;">
                  ${!isLive ? `<button class="btn btn-primary btn-sm" data-action="publish-release" data-id="${escapeHtml(String(r.id))}" data-name="v${escapeHtml(r.version_name || '')}">Publish</button>` : `<button class="btn btn-secondary btn-sm" data-action="toggle-release-status" data-id="${escapeHtml(String(r.id))}" data-enable="false">Disable</button>`}
                  <a href="/api/app/download/${r.id}" download="${escapeHtml(r.file_name || 'app-release.apk')}" class="btn btn-secondary btn-sm" style="text-decoration:none;">Download</a>
                  <button class="btn btn-danger btn-sm" data-action="delete-release" data-id="${escapeHtml(String(r.id))}" data-name="v${escapeHtml(r.version_name || '')}">Delete</button>
                </div>
              </td>
            </tr>
          `;
        }).join('') + (releasesHasMore ? `<tr><td colspan="7" style="text-align:center;font-size:12px;color:var(--text-muted);padding:10px;">Scroll down to load older releases...</td></tr>` : '');
      } catch (err) {
        if (!append) {
          tbody.innerHTML = `<tr><td colspan="7" class="empty-state" style="color:var(--negative);">${escapeHtml(err.message)}</td></tr>`;
        }
      } finally {
        releasesLoading = false;
      }
    }

    document.getElementById('btnRefreshReleases').addEventListener('click', () => {
      loadReleases();
      showToast('Releases refreshed');
    });

    // Upload APK Release
    const releaseUploadForm = document.getElementById('releaseUploadForm');
    const releaseUploadAlert = document.getElementById('releaseUploadAlert');
    const uploadProgressBarContainer = document.getElementById('uploadProgressBarContainer');
    const uploadProgressBar = document.getElementById('uploadProgressBar');
    const uploadProgressText = document.getElementById('uploadProgressText');
    const btnUploadRelease = document.getElementById('btnUploadRelease');

    releaseUploadForm.addEventListener('submit', (e) => {
      e.preventDefault();
      releaseUploadAlert.style.display = 'none';

      const fileInput = document.getElementById('releaseApkFile');
      if (!fileInput.files || fileInput.files.length === 0) {
        releaseUploadAlert.textContent = 'Please choose an .apk file';
        releaseUploadAlert.style.display = 'block';
        return;
      }

      const file = fileInput.files[0];
      if (!file.name.toLowerCase().endsWith('.apk')) {
        releaseUploadAlert.textContent = 'Only files with .apk extension are permitted.';
        releaseUploadAlert.style.display = 'block';
        return;
      }

      const appId = document.getElementById('releaseAppId').value;
      const versionName = document.getElementById('releaseVersionName').value.trim();
      const versionCode = document.getElementById('releaseVersionCode').value;
      const minVersionCode = document.getElementById('releaseMinVersionCode').value || '1';
      const updateRequired = document.getElementById('releaseUpdateRequired').checked;
      const publishImmediately = document.getElementById('releasePublishImmediately').checked;
      const releaseNotes = document.getElementById('releaseNotes').value.trim();

      const formData = new FormData();
      formData.append('apkFile', file);
      formData.append('appId', appId);
      formData.append('versionName', versionName);
      formData.append('versionCode', versionCode);
      formData.append('minimumSupportedVersion', minVersionCode);
      formData.append('updateRequired', String(updateRequired));
      formData.append('publishImmediately', String(publishImmediately));
      formData.append('releaseNotes', releaseNotes);

      uploadProgressBarContainer.style.display = 'block';
      uploadProgressBar.style.width = '0%';
      uploadProgressText.textContent = '0%';
      btnUploadRelease.disabled = true;

      const xhr = new XMLHttpRequest();
      xhr.open('POST', '/api/app/upload');
      xhr.withCredentials = true;
      if (currentToken) xhr.setRequestHeader('Authorization', `Bearer ${currentToken}`);

      xhr.upload.onprogress = (evt) => {
        if (evt.lengthComputable) {
          const percent = Math.round((evt.loaded / evt.total) * 100);
          uploadProgressBar.style.width = `${percent}%`;
          uploadProgressText.textContent = `${percent}%`;
        }
      };

      xhr.onload = () => {
        btnUploadRelease.disabled = false;
        uploadProgressBarContainer.style.display = 'none';

        try {
          const res = JSON.parse(xhr.responseText);
          if (xhr.status >= 200 && xhr.status < 300 && res.success) {
            showToast(res.message || 'Release uploaded successfully!');
            releaseUploadForm.reset();
            setReleaseAppTab(appId);
          } else {
            releaseUploadAlert.textContent = res.error || 'Upload failed.';
            releaseUploadAlert.style.display = 'block';
          }
        } catch {
          releaseUploadAlert.textContent = 'Unexpected server response.';
          releaseUploadAlert.style.display = 'block';
        }
      };

      xhr.onerror = () => {
        btnUploadRelease.disabled = false;
        uploadProgressBarContainer.style.display = 'none';
        releaseUploadAlert.textContent = 'Network error while uploading APK.';
        releaseUploadAlert.style.display = 'block';
      };

      xhr.send(formData);
    });

    window.handlePublishRelease = async function(releaseId, label) {
      if (!confirm(`Publish / roll back active release to ${label}?`)) return;
      try {
        const res = await fetch(`/api/app/releases/${releaseId}/publish`, { credentials: 'same-origin',
          method: 'POST',
          ...(currentToken ? { headers: { 'Authorization': `Bearer ${currentToken}` } } : {})
        });
        const data = await res.json();
        if (!res.ok || !data.success) throw new Error(data.error || 'Failed to publish release');
        showToast(data.message || 'Release published');
        loadReleases();
      } catch (err) {
        showToast('Error: ' + err.message);
      }
    };

    window.handleToggleReleaseStatus = async function(releaseId, enable) {
      try {
        const res = await fetch(`/api/app/releases/${releaseId}`, { credentials: 'same-origin',
          method: 'PATCH',
          headers: {
            'Content-Type': 'application/json',
            ...(currentToken ? { 'Authorization': `Bearer ${currentToken}` } : {})
          },
          body: JSON.stringify({ isActive: enable, releaseStatus: enable ? 'published' : 'disabled' })
        });
        const data = await res.json();
        if (!res.ok || !data.success) throw new Error(data.error || 'Failed to update release status');
        showToast(data.message || 'Release updated');
        loadReleases();
      } catch (err) {
        showToast('Error: ' + err.message);
      }
    };

    // Delete Release
    window.handleDeleteRelease = async function(releaseId, label) {
      if (!confirm(`Are you sure you want to permanently delete release ${label}?`)) return;

      try {
        const res = await fetch(`/api/app/releases/${releaseId}`, { credentials: 'same-origin',
          method: 'DELETE',
          ...(currentToken ? { headers: { 'Authorization': `Bearer ${currentToken}` } } : {})
        });
        const data = await res.json();
        if (!res.ok || !data.success) throw new Error(data.error || 'Failed to delete release');

        showToast(data.message || 'Release deleted');
        loadReleases();
      } catch (err) {
        showToast('Error: ' + err.message);
      }
    };

    // ============================================================================
    // SYSTEM ENVIRONMENT & STORAGE MANAGEMENT LOGIC
    // ============================================================================
    let cachedSysFiles = [];
    let selectedSysFiles = new Set();

    async function loadSystemDashboard() {
      try {
        const res = await apiRequest('/system/environment');
        if (!res.success || !res.environment) return;
        const env = res.environment;

        // OS Telemetry
        const osBadge = document.getElementById('sysOsBadge');
        if (osBadge) osBadge.textContent = env.os.platform;
        const osRel = document.getElementById('sysOsRelease');
        if (osRel) osRel.textContent = `${env.os.platform} (${env.os.release})`;
        const arch = document.getElementById('sysArch');
        if (arch) arch.textContent = env.os.arch;
        const host = document.getElementById('sysHostname');
        if (host) host.textContent = env.os.hostname;
        const uptime = document.getElementById('sysUptime');
        if (uptime) uptime.textContent = env.os.uptimeFormatted;

        // CPU Telemetry
        const cpuCores = document.getElementById('sysCpuCores');
        if (cpuCores) cpuCores.textContent = `${env.cpu.cores} Cores`;
        const cpuModel = document.getElementById('sysCpuModel');
        if (cpuModel) cpuModel.textContent = env.cpu.model;
        const cpuSpeed = document.getElementById('sysCpuSpeed');
        if (cpuSpeed) cpuSpeed.textContent = `${env.cpu.speedMHz} MHz`;
        const cpuLoad = document.getElementById('sysCpuLoad');
        if (cpuLoad) cpuLoad.textContent = env.cpu.loadAvg.join(', ');

        // Memory & Process Telemetry
        const memPct = document.getElementById('sysMemPct');
        if (memPct) memPct.textContent = `${env.memory.usedPercent}% Used`;
        const memTotal = document.getElementById('sysMemTotal');
        if (memTotal) memTotal.textContent = env.memory.totalFormatted;
        const memFree = document.getElementById('sysMemFree');
        if (memFree) memFree.textContent = env.memory.freeFormatted;
        const procRss = document.getElementById('sysProcRss');
        if (procRss) procRss.textContent = env.process.memoryUsage.rssFormatted;
        const nodeVer = document.getElementById('sysNodeVer');
        if (nodeVer) nodeVer.textContent = `${env.process.nodeVersion} (v8 ${env.process.v8Version})`;

        // Database Telemetry
        const dbName = document.getElementById('sysDbName');
        if (dbName) dbName.textContent = env.database.db;
        const dbSize = document.getElementById('sysDbSize');
        if (dbSize) dbSize.textContent = env.database.size;
        const callsTbl = env.database.tables?.find(t => t.tableName === 'call_logs');
        const chatTbl = env.database.tables?.find(t => t.tableName === 'chat_messages');
        const dbCalls = document.getElementById('sysDbCallsSize');
        if (dbCalls) dbCalls.textContent = callsTbl ? `${callsTbl.size} (${callsTbl.rowCount} rows)` : '--';
        const dbChat = document.getElementById('sysDbChatSize');
        if (dbChat) dbChat.textContent = chatTbl ? `${chatTbl.size} (${chatTbl.rowCount} rows)` : '--';

        // Storage Breakdown
        const sTotal = document.getElementById('storageTotalStats');
        if (sTotal) sTotal.textContent = `${env.storage.totalFilesCount} files (${env.storage.totalStorageFormatted})`;
        const sDl = document.getElementById('storageDownloadsStats');
        if (sDl) sDl.textContent = `${env.storage.categories.downloads.count} (${env.storage.categories.downloads.formatted})`;
        const sAv = document.getElementById('storageAvatarsStats');
        if (sAv) sAv.textContent = `${env.storage.categories.avatars.count} (${env.storage.categories.avatars.formatted})`;
        const sChat = document.getElementById('storageChatMediaStats');
        if (sChat) sChat.textContent = `${env.storage.categories.chatMedia.count} (${env.storage.categories.chatMedia.formatted})`;

        // Backblaze B2 Telemetry
        const b2 = env.storage?.b2Cloud;
        if (b2 && b2.isConfigured) {
          const b2Badge = document.getElementById('sysB2Badge');
          if (b2Badge) {
            b2Badge.textContent = 'Connected';
            b2Badge.style.color = '#10b981';
            b2Badge.style.background = 'rgba(16, 185, 129, 0.15)';
          }
          const b2Bucket = document.getElementById('sysB2Bucket');
          if (b2Bucket) b2Bucket.textContent = b2.bucketName;
          const b2Region = document.getElementById('sysB2Region');
          if (b2Region) b2Region.textContent = b2.region;
          const b2Objs = document.getElementById('sysB2TotalObjects');
          if (b2Objs) b2Objs.textContent = `${b2.totalObjects} objects`;
          const b2Used = document.getElementById('sysB2UsedFormatted');
          if (b2Used) b2Used.textContent = b2.totalFormatted;
          const b2Pct = document.getElementById('sysB2Pct');
          if (b2Pct) b2Pct.textContent = `${b2.usedPercentage}%`;
          const b2Bar = document.getElementById('sysB2ProgressBar');
          if (b2Bar) b2Bar.style.width = `${Math.min(b2.usedPercentage, 100)}%`;
          const b2Rem = document.getElementById('sysB2Remaining');
          if (b2Rem) b2Rem.textContent = `${b2.remainingFormatted} free`;

          // B2 Container Badges
          const b2TotStats = document.getElementById('b2TotalStats');
          if (b2TotStats) b2TotStats.textContent = `${b2.totalObjects} objects (${b2.totalFormatted})`;
          const b2AvStats = document.getElementById('b2AvatarsStats');
          if (b2AvStats) b2AvStats.textContent = `${b2.categories?.avatars?.count || 0} (${b2.categories?.avatars?.formatted || '0 B'})`;
          const b2ChatStats = document.getElementById('b2ChatMediaStats');
          if (b2ChatStats) b2ChatStats.textContent = `${b2.categories?.chatMedia?.count || 0} (${b2.categories?.chatMedia?.formatted || '0 B'})`;
          const b2MedStats = document.getElementById('b2MediaStats');
          if (b2MedStats) {
            const vCount = (b2.categories?.videos?.count || 0) + (b2.categories?.documents?.count || 0) + (b2.categories?.uploads?.count || 0);
            b2MedStats.textContent = `${vCount} (${b2.categories?.videos?.formatted || '0 B'})`;
          }
        } else if (b2 && !b2.isConfigured) {
          const b2Badge = document.getElementById('sysB2Badge');
          if (b2Badge) {
            b2Badge.textContent = 'Unconfigured';
            b2Badge.style.color = '#ef4444';
            b2Badge.style.background = 'rgba(239, 68, 68, 0.15)';
          }
        }
      } catch (err) {
        showToast('Error loading environment telemetry: ' + err.message);
      }
      loadGamesMonitoring();
    }

    async function loadGamesMonitoring() {
      try {
        const res = await apiRequest('/games/monitor');
        if (!res || !res.success || !res.monitoring) return;
        const m = res.monitoring;
        const s = m.summary || {};
        const setTxt = (id, val) => { const el = document.getElementById(id); if (el) el.textContent = val; };
        setTxt('gmActiveCount', String(s.activeSessions ?? 0));
        setTxt('gmWaitingCount', String(s.waitingInvitations ?? 0));
        setTxt('gmCompletedCount', String(s.completedGames ?? 0));
        setTxt('gmExpiredCount', String((s.expiredSessions ?? 0) + (s.cancelledSessions ?? 0)));
        setTxt('gmConnectedPlayers', String(s.connectedPlayers ?? 0));

        const c = m.cleanup || {};
        const cleanupEl = document.getElementById('gmCleanupSummary');
        if (cleanupEl) {
          const lastRun = c.lastRunAt ? new Date(c.lastRunAt).toLocaleTimeString() : 'Not yet run';
          const failCount = Array.isArray(m.recentFailures) ? m.recentFailures.length : 0;
          cleanupEl.textContent = `Cleanup runs: ${c.totalRuns || 0} | Last run: ${lastRun} (${c.lastDurationMs || 0}ms) | Expired Invites: ${c.expiredInvitationsMarked || 0} | Expired Sessions: ${(c.staleSlSessionsExpired || 0) + (c.staleTcSessionsExpired || 0) + (c.staleTttGamesExpired || 0)} | Recent Failures: ${failCount}`;
        }

        const tbody = document.getElementById('gmActiveSessionsBody');
        if (tbody) {
          const rows = Array.isArray(m.activeSessions) ? m.activeSessions : [];
          if (rows.length === 0) {
            tbody.innerHTML = '<tr><td colspan="5" class="empty-state">No active game sessions right now.</td></tr>';
          } else {
            tbody.innerHTML = rows.map(r => `
              <tr>
                <td>${escapeHtml(r.game_type || 'game')}</td>
                <td>${escapeHtml((r.player1_name || 'P1') + ' vs ' + (r.player2_name || 'P2'))}</td>
                <td><span class="badge">${escapeHtml(r.status || '')}</span></td>
                <td>v${Number(r.version || 1)}</td>
                <td>${r.updated_at ? new Date(r.updated_at).toLocaleTimeString() : '--'}</td>
              </tr>
            `).join('');
          }
        }
      } catch (err) {
        const tbody = document.getElementById('gmActiveSessionsBody');
        if (tbody) {
          tbody.innerHTML = `<tr><td colspan="5" class="empty-state" style="color:var(--negative);">${escapeHtml(getErrorMessage(err, 'Failed to load game monitor'))}</td></tr>`;
        }
      }
    }

    let b2SearchTimeout = null;
    function debounceB2Search() {
      clearTimeout(b2SearchTimeout);
      b2SearchTimeout = setTimeout(() => {
        loadB2StatsAndFiles();
      }, 300);
    }

    async function loadB2StatsAndFiles() {
      const tbody = document.getElementById('b2FilesTableBody');
      if (!tbody) return;
      const category = document.getElementById('b2CategoryFilter')?.value || 'all';
      const search = document.getElementById('b2FileSearch')?.value || '';

      try {
        const query = new URLSearchParams();
        if (category && category !== 'all') query.append('category', category);
        if (search && search.trim()) query.append('search', search.trim());

        const res = await apiRequest(`/b2/files?${query.toString()}`);
        const files = res.files || [];

        if (files.length === 0) {
          tbody.innerHTML = '<tr><td colspan="6" class="empty-state">No objects found in Backblaze B2 bucket.</td></tr>';
          return;
        }

        tbody.innerHTML = files.map(f => {
          const uploadDate = f.created_at ? new Date(f.created_at).toLocaleString() : '--';
          let categoryBadgeColor = '#10b981';
          if (f.file_category === 'chat-media') categoryBadgeColor = '#0ea5e9';
          else if (f.file_category === 'videos') categoryBadgeColor = '#ec4899';
          else if (f.file_category === 'documents') categoryBadgeColor = '#f59e0b';
          else if (f.file_category === 'avatars') categoryBadgeColor = '#06b6d4';

          return `
            <tr>
              <td>
                <div style="display: flex; align-items: center; gap: 8px;">
                  <span style="font-size: 16px;">☁️</span>
                  <div style="font-weight: 500; word-break: break-all;">
                    <a href="${escapeHtml(f.accessUrl)}" target="_blank" class="admin-file-link">
                      ${escapeHtml(f.original_file_name || f.object_key)}
                    </a>
                    <div style="font-size: 11px; color: var(--text-muted); font-family: monospace;">${escapeHtml(f.object_key)}</div>
                  </div>
                </div>
              </td>
              <td>
                <span class="badge" style="border: 1px solid var(--hairline); color: ${categoryBadgeColor};">
                  ${escapeHtml(f.file_category || 'uploads')}
                </span>
              </td>
              <td class="cell-mono" style="font-size: 11px;">${escapeHtml(f.mime_type || '--')}</td>
              <td class="cell-mono">${escapeHtml(f.fileSizeFormatted)}</td>
              <td style="font-size: 12px; color: var(--text-secondary);">${escapeHtml(uploadDate)}</td>
              <td style="text-align: right; white-space: nowrap;">
                <div style="display: inline-flex; gap: 6px;">
                  <a href="${escapeHtml(f.accessUrl)}" target="_blank" class="btn btn-secondary btn-sm" style="padding: 4px 8px; font-size: 12px;" title="View / Stream file">
                    <svg width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M7 10l5 5 5-5M12 15V3"/></svg>
                  </a>
                  <button class="btn btn-secondary btn-sm" style="padding: 4px 8px; font-size: 12px;" data-action="copy-b2-url" data-key="${escapeHtml(f.object_key || '')}" title="Generate & Copy Temporary Presigned URL">
                    <svg width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><path d="M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71"/><path d="M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71"/></svg>
                  </button>
                  <button class="btn btn-secondary btn-sm" style="padding: 4px 8px; font-size: 12px; color: var(--negative);" data-action="delete-b2-file" data-key="${escapeHtml(f.object_key || '')}" title="Delete from Backblaze B2">
                    <svg width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><polyline points="3 6 5 6 21 6"/><path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6m3 0V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2"/></svg>
                  </button>
                </div>
              </td>
            </tr>
          `;
        }).join('');
      } catch (err) {
        tbody.innerHTML = `<tr><td colspan="6" class="empty-state" style="color: var(--negative);">Failed to load Backblaze B2 files: ${escapeHtml(err.message)}</td></tr>`;
      }
    }

    async function handleB2AdminUpload(event) {
      const file = event.target.files?.[0];
      if (!file) return;

      const formData = new FormData();
      formData.append('file', file);
      formData.append('category', 'uploads');

      showToast(`Uploading ${file.name} to Backblaze B2...`);
      try {
        const res = await fetch('/api/storage/upload', {
          method: 'POST',
          credentials: 'same-origin',
          body: formData
        });
        const data = await res.json();
        if (!res.ok || !data.success) {
          throw new Error(data.error || 'Upload failed');
        }
        showToast(`Successfully uploaded ${file.name} to Backblaze B2!`);
        event.target.value = '';
        await loadSystemDashboard();
        await loadB2StatsAndFiles();
      } catch (err) {
        showToast(`Upload error: ${err.message}`);
      }
    }

    async function copyB2PresignedUrl(objectKey) {
      try {
        const res = await apiRequest('/storage/presigned-download', {
          method: 'POST',
          body: JSON.stringify({ objectKey, expiresInSeconds: 3600 })
        });
        if (res.downloadUrl) {
          await navigator.clipboard.writeText(res.downloadUrl);
          showToast('Presigned download URL copied to clipboard! (Valid for 1 hour)');
        }
      } catch (err) {
        showToast('Failed to generate presigned URL: ' + err.message);
      }
    }

    async function deleteSingleB2File(objectKey) {
      if (!confirm(`Are you sure you want to permanently delete '${objectKey}' from Backblaze B2 cloud storage?`)) return;

      try {
        const res = await apiRequest('/b2/file', {
          method: 'DELETE',
          body: JSON.stringify({ objectKey })
        });
        if (res.success) {
          showToast(`Deleted '${objectKey}' from Backblaze B2.`);
          await loadSystemDashboard();
          await loadB2StatsAndFiles();
        } else {
          showToast(`Deletion failed: ${res.error}`);
        }
      } catch (err) {
        showToast(`Error deleting file: ${err.message}`);
      }
    }

    async function loadSystemFiles() {
      const tbody = document.getElementById('sysFilesTableBody');
      const category = document.getElementById('sysCategoryFilter')?.value || 'all';
      const search = document.getElementById('sysFileSearch')?.value || '';

      try {
        const query = new URLSearchParams();
        if (category && category !== 'all') query.append('category', category);
        if (search && search.trim()) query.append('search', search.trim());

        const res = await apiRequest(`/system/files?${query.toString()}`);
        cachedSysFiles = res.files || [];
        selectedSysFiles.clear();
        updateSelectedFilesUi();

        if (cachedSysFiles.length === 0) {
          tbody.innerHTML = '<tr><td colspan="6" class="empty-state">No stored files found.</td></tr>';
          return;
        }

        tbody.innerHTML = cachedSysFiles.map(f => {
          const modDate = f.modifiedAt ? new Date(f.modifiedAt).toLocaleString() : '--';
          let categoryBadgeColor = 'var(--text-secondary)';
          if (f.category === 'downloads') categoryBadgeColor = 'var(--primary)';
          else if (f.category === 'avatars') categoryBadgeColor = '#10b981';
          else if (f.category === 'chat_media') categoryBadgeColor = '#0ea5e9';

          return `
            <tr>
              <td style="text-align: center;">
                <input type="checkbox" class="sys-file-checkbox" data-relpath="${escapeHtml(f.relPath)}" data-change-action="toggle-sys-file" data-relpath="${escapeHtml(f.relPath || '')}">
              </td>
              <td>
                <div style="display: flex; align-items: center; gap: 8px;">
                  <span style="font-size: 16px;">${getFileIcon(f.ext)}</span>
                  <div style="font-weight: 500; word-break: break-all;">
                    <a href="${escapeHtml(f.url)}" target="_blank" class="admin-file-link">
                      ${escapeHtml(f.name)}
                    </a>
                  </div>
                </div>
              </td>
              <td>
                <span class="badge" style="border: 1px solid var(--hairline); color: ${categoryBadgeColor};">
                  ${escapeHtml(f.categoryLabel)}
                </span>
              </td>
              <td class="cell-mono">${escapeHtml(f.sizeFormatted)}</td>
              <td style="font-size: 12px; color: var(--text-secondary);">${escapeHtml(modDate)}</td>
              <td style="text-align: right; white-space: nowrap;">
                <div style="display: inline-flex; gap: 6px;">
                  <a href="${escapeHtml(f.url)}" download="${escapeHtml(f.name)}" class="btn btn-secondary btn-sm" style="padding: 4px 8px; font-size: 12px;" title="Download file">
                    <svg width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M7 10l5 5 5-5M12 15V3"/></svg>
                  </a>
                  <button class="btn btn-secondary btn-sm" style="padding: 4px 8px; font-size: 12px; color: var(--negative);" data-action="delete-sys-file" data-relpath="${escapeHtml(f.relPath || '')}" data-name="${escapeHtml(f.name || '')}" title="Delete file">
                    <svg width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><polyline points="3 6 5 6 21 6"/><path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6m3 0V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2"/></svg>
                  </button>
                </div>
              </td>
            </tr>
          `;
        }).join('');
      } catch (err) {
        tbody.innerHTML = `<tr><td colspan="6" class="empty-state" style="color: var(--negative);">Failed to load files: ${escapeHtml(err.message)}</td></tr>`;
      }
    }

    function getFileIcon(ext) {
      ext = (ext || '').toLowerCase();
      if (['jpg', 'jpeg', 'png', 'webp', 'gif'].includes(ext)) {
        return '<svg width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><rect x="3" y="3" width="18" height="18" rx="2"/><circle cx="8.5" cy="8.5" r="1.5"/><polyline points="21 15 16 10 5 21"/></svg>';
      }
      if (['mp4', 'mov', 'webm', 'mkv'].includes(ext)) {
        return '<svg width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><rect x="2" y="2" width="20" height="20" rx="2.18"/><line x1="7" y1="2" x2="7" y2="22"/><line x1="17" y1="2" x2="17" y2="22"/><line x1="2" y1="12" x2="22" y2="12"/><line x1="2" y1="7" x2="7" y2="7"/><line x1="2" y1="17" x2="7" y2="17"/><line x1="17" y1="17" x2="22" y2="17"/><line x1="17" y1="7" x2="22" y2="7"/></svg>';
      }
      if (['mp3', 'wav', 'ogg', 'm4a'].includes(ext)) {
        return '<svg width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><path d="M9 18V5l12-2v13"/><circle cx="6" cy="18" r="3"/><circle cx="18" cy="16" r="3"/></svg>';
      }
      if (ext === 'apk') {
        return '<svg width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><polyline points="16.5 9.4 7.55 4.24"/><polyline points="3.29 7 12 12.02 20.71 7"/><line x1="12" y1="22.08" x2="12" y2="12"/><path d="M21 16.5V7.5a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 7.5v9a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16.5z"/></svg>';
      }
      return '<svg width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.5" viewBox="0 0 24 24"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><polyline points="14 2 14 8 20 8"/></svg>';
    }

    window.toggleSelectSysFile = function(relPath) {
      if (selectedSysFiles.has(relPath)) {
        selectedSysFiles.delete(relPath);
      } else {
        selectedSysFiles.add(relPath);
      }
      updateSelectedFilesUi();
    };

    function updateSelectedFilesUi() {
      const countEl = document.getElementById('selectedFilesCount');
      const delBtn = document.getElementById('btnDeleteSelectedFiles');
      const selectAll = document.getElementById('selectAllSysFiles');

      const count = selectedSysFiles.size;
      if (countEl) countEl.textContent = count;
      if (delBtn) delBtn.disabled = (count === 0);
      if (selectAll && cachedSysFiles.length > 0) {
        selectAll.checked = (count === cachedSysFiles.length);
      }
    }

    document.getElementById('selectAllSysFiles')?.addEventListener('change', (e) => {
      const checked = e.target.checked;
      selectedSysFiles.clear();
      if (checked) {
        for (const f of cachedSysFiles) {
          selectedSysFiles.add(f.relPath);
        }
      }
      document.querySelectorAll('.sys-file-checkbox').forEach(cb => cb.checked = checked);
      updateSelectedFilesUi();
    });

    window.deleteSingleSystemFile = async function(relPath, fileName) {
      if (!confirm(`Are you sure you want to permanently delete "${fileName}"?`)) return;

      try {
        const res = await apiRequest(`/system/files?path=${encodeURIComponent(relPath)}`, { method: 'DELETE' });
        showToast(res.message || 'File deleted successfully');
        loadSystemDashboard();
        loadSystemFiles();
      } catch (err) {
        showToast('Error deleting file: ' + err.message);
      }
    };

    document.getElementById('btnDeleteSelectedFiles')?.addEventListener('click', async () => {
      if (selectedSysFiles.size === 0) return;
      if (!confirm(`Permanently delete ${selectedSysFiles.size} selected file(s)?`)) return;

      try {
        const paths = Array.from(selectedSysFiles);
        const res = await apiRequest('/system/files/batch-delete', {
          method: 'POST',
          body: JSON.stringify({ paths })
        });
        showToast(`Deleted ${res.deletedCount} file(s), freed ${res.freedFormatted}`);
        loadSystemDashboard();
        loadSystemFiles();
      } catch (err) {
        showToast('Batch delete error: ' + err.message);
      }
    });

    document.getElementById('btnCleanOldApks')?.addEventListener('click', async () => {
      if (!confirm('This will clean older APK builds from storage, preserving the latest 2 versions and app-release.apk. Continue?')) return;

      try {
        const res = await apiRequest('/system/storage/clean', {
          method: 'POST',
          body: JSON.stringify({ target: 'old_releases' })
        });
        showToast(`Clean complete: Removed ${res.deletedCount} old build(s), freed ${res.freedFormatted}`);
        loadSystemDashboard();
        loadSystemFiles();
      } catch (err) {
        showToast('Clean error: ' + err.message);
      }
    });

    document.getElementById('btnRefreshSystem')?.addEventListener('click', () => {
      loadSystemDashboard();
      loadSystemFiles();
    });

    document.getElementById('sysCategoryFilter')?.addEventListener('change', () => {
      loadSystemFiles();
    });

    document.getElementById('sysFileSearch')?.addEventListener('input', debounce(() => {
      loadSystemFiles();
    }, 300));

    let leafletMap = null;
    let leafletLayers = null;
    let leafletLoadPromise = null;

    function ensureLeafletLoaded() {
      if (typeof L !== 'undefined') return Promise.resolve(true);
      if (leafletLoadPromise) return leafletLoadPromise;
      leafletLoadPromise = new Promise((resolve) => {
        if (!document.getElementById('leaflet-css-lazy')) {
          const link = document.createElement('link');
          link.id = 'leaflet-css-lazy';
          link.rel = 'stylesheet';
          link.href = 'https://unpkg.com/leaflet@1.9.4/dist/leaflet.css';
          link.crossOrigin = '';
          document.head.appendChild(link);
        }
        const existing = document.getElementById('leaflet-js-lazy');
        if (existing) {
          existing.addEventListener('load', () => resolve(typeof L !== 'undefined'));
          existing.addEventListener('error', () => resolve(false));
          return;
        }
        const script = document.createElement('script');
        script.id = 'leaflet-js-lazy';
        script.src = 'https://unpkg.com/leaflet@1.9.4/dist/leaflet.js';
        script.crossOrigin = '';
        script.onload = () => resolve(typeof L !== 'undefined');
        script.onerror = () => resolve(false);
        document.head.appendChild(script);
      });
      return leafletLoadPromise;
    }
    let cachedLocDevices = [];
    let cachedTravelDates = [];
    let locViewMode = 'stops'; // 'dates' | 'stops'

    function renderLocDeviceOptions(filterText = '') {
      const sel = document.getElementById('locDeviceSelect');
      if (!sel) return;
      const prev = sel.value;
      const q = (filterText || '').trim().toLowerCase();
      const filtered = cachedLocDevices.filter(d => {
        if (!q) return true;
        const name = (d.device_name || '').toLowerCase();
        const custom = (d.custom_name || '').toLowerCase();
        const model = (d.model || '').toLowerCase();
        const hw = (d.hardware_id || '').toLowerCase();
        return name.includes(q) || custom.includes(q) || model.includes(q) || hw.includes(q);
      });
      sel.innerHTML = '<option value="all">All Devices</option>' + filtered.map(d =>
        `<option value="${d.id}">${escapeHtml(formatDeviceLabel(d))} (${d.total_points || 0} pts)</option>`
      ).join('');
      if (prev && sel.querySelector(`option[value="${prev}"]`)) {
        sel.value = prev;
      } else if (q && filtered.length === 1) {
        sel.value = filtered[0].id;
      }
    }

    function renderTravelDatesList() {
      locViewMode = 'dates';
      const titleEl = document.getElementById('locPanelTitle');
      const backBtn = document.getElementById('btnBackToTravelDates');
      const countEl = document.getElementById('locStopsCountLabel');
      const listEl = document.getElementById('locationTimelineList');
      if (titleEl) titleEl.textContent = 'Travel Dates';
      if (backBtn) backBtn.style.display = 'none';
      if (countEl) countEl.textContent = `${cachedTravelDates.length} day(s) recorded`;
      if (!listEl) return;

      if (!cachedTravelDates || cachedTravelDates.length === 0) {
        listEl.innerHTML = '<div style="text-align:center;color:var(--text-muted);padding:36px 12px;font-size:13px;">No travel dates recorded for this device yet.</div>';
        return;
      }

      listEl.innerHTML = cachedTravelDates.map(d => {
        const firstTime = d.first_at ? new Date(d.first_at).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) : '';
        const lastTime = d.last_at ? new Date(d.last_at).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) : '';
        return `
          <button type="button" class="loc-date-row" data-date="${escapeHtml(d.travel_date)}" style="width:100%;text-align:left;background:var(--surface-deep);border:1px solid var(--hairline);border-radius:8px;padding:10px 12px;cursor:pointer;display:flex;justify-content:space-between;align-items:center;gap:8px;">
            <div>
              <div style="font-weight:600;font-size:13px;color:var(--text-primary);">${escapeHtml(d.travel_date)}</div>
              <div class="cell-mono" style="font-size:11px;color:var(--text-secondary);margin-top:2px;">${firstTime} – ${lastTime}</div>
            </div>
            <span class="badge badge-neutral" style="font-size:11px;">${d.point_count || 0} pts →</span>
          </button>`;
      }).join('');

      listEl.querySelectorAll('.loc-date-row').forEach(btn => {
        btn.addEventListener('click', () => {
          const pickedDate = btn.getAttribute('data-date');
          const dateInput = document.getElementById('locDateInput');
          if (dateInput && pickedDate) dateInput.value = pickedDate;
          locViewMode = 'stops';
          loadLocationTimeline();
        });
      });
    }

    async function loadLocationTimeline(showDatesOnDevicePick = false) {
      const dateInput = document.getElementById('locDateInput');
      if (dateInput && !dateInput.value) {
        dateInput.value = new Date().toISOString().slice(0, 10);
      }
      const deviceId = document.getElementById('locDeviceSelect')?.value || 'all';
      const dateVal = dateInput?.value || new Date().toISOString().slice(0, 10);
      await ensureLeafletLoaded();

      if (typeof L !== 'undefined') {
        if (!leafletMap) {
          leafletMap = L.map('locationMap').setView([20.5937, 78.9629], 5);
          L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
            attribution: '&copy; OpenStreetMap contributors'
          }).addTo(leafletMap);
          leafletLayers = L.layerGroup().addTo(leafletMap);
        }
        setTimeout(() => leafletMap.invalidateSize(), 120);
      }

      try {
        const locResp = await fetch(`/api/location/admin/timeline?deviceId=${encodeURIComponent(deviceId)}&date=${encodeURIComponent(dateVal)}`, { credentials: 'same-origin' });
        const res = await locResp.json();
        if (!locResp.ok) throw new Error(res.error || `HTTP ${locResp.status}`);

        if (Array.isArray(res.devices)) {
          cachedLocDevices = res.devices;
          renderLocDeviceOptions(document.getElementById('locDeviceSearch')?.value || '');
        }
        cachedTravelDates = Array.isArray(res.travelDates) ? res.travelDates : [];

        const points = res.points || [];
        const stops = res.stops || [];
        const badge = document.getElementById('locSummaryBadge');
        if (badge) badge.textContent = `${points.length} pts · ${stops.length} stops · ${res.totalDistanceKm || 0} km`;

        if (showDatesOnDevicePick && deviceId !== 'all') {
          renderTravelDatesList();
        } else {
          locViewMode = 'stops';
          const titleEl = document.getElementById('locPanelTitle');
          const backBtn = document.getElementById('btnBackToTravelDates');
          const stopsLabel = document.getElementById('locStopsCountLabel');
          if (titleEl) titleEl.textContent = `Stops (${dateVal})`;
          if (backBtn) backBtn.style.display = cachedTravelDates.length > 0 ? 'inline-flex' : 'none';
          if (stopsLabel) stopsLabel.textContent = `${stops.length} visited place(s)`;

          const listEl = document.getElementById('locationTimelineList');
          if (listEl) {
            window.__locStopsAll = stops;
            window.__locStopsRendered = Math.min(35, stops.length);
            if (stops.length === 0) {
              listEl.innerHTML = '<div style="text-align:center;color:var(--text-muted);padding:36px 12px;font-size:13px;">No location points recorded for this date yet. Offline points will appear automatically once the device syncs.</div>';
            } else {
              window.renderLocationStopsChunk(listEl, stops, 0, window.__locStopsRendered, false);
            }
          }
        }

        if (typeof L !== 'undefined') {
          if (!leafletMap) {
            leafletMap = L.map('locationMap').setView([20.5937, 78.9629], 5);
            L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
              attribution: '&copy; OpenStreetMap contributors'
            }).addTo(leafletMap);
            leafletLayers = L.layerGroup().addTo(leafletMap);
          }
          setTimeout(() => leafletMap.invalidateSize(), 120);
          leafletLayers.clearLayers();
          if (points.length > 0) {
            const latlngs = points.map(p => [p.latitude, p.longitude]);
            L.polyline(latlngs, { color: '#3b82f6', weight: 4, opacity: 0.85 }).addTo(leafletLayers);
            stops.forEach((s, idx) => {
              L.circleMarker([s.latitude, s.longitude], { radius: 8, color: '#10b981', fillColor: '#10b981', fillOpacity: 0.9 })
                .bindPopup(`<b>Stop #${idx + 1}</b><br>${new Date(s.arrivalAt).toLocaleTimeString()} - ${new Date(s.departureAt).toLocaleTimeString()}<br>${s.latitude}, ${s.longitude}`)
                .addTo(leafletLayers);
            });
            leafletMap.fitBounds(L.latLngBounds(latlngs), { padding: [28, 28], maxZoom: 16 });
          }
        }
      } catch (err) {
        showToast('Location timeline error: ' + err.message);
      }
    }

    document.getElementById('locDeviceSearch')?.addEventListener('input', debounce((e) => {
      renderLocDeviceOptions(e.target.value);
    }, 300));
    document.getElementById('btnSubmitLocation')?.addEventListener('click', () => loadLocationTimeline(false));
    document.getElementById('btnRefreshLocation')?.addEventListener('click', () => loadLocationTimeline(false));
    document.getElementById('btnRequestLiveLocation')?.addEventListener('click', async () => {
      const deviceId = document.getElementById('locDeviceSelect')?.value;
      if (!deviceId || deviceId === 'all') {
        showToast('Please select a specific device first.');
        return;
      }
      const btn = document.getElementById('btnRequestLiveLocation');
      if (btn) { btn.disabled = true; btn.textContent = 'Requesting...'; }
      try {
        const resp = await fetch('/api/location/admin/request', { credentials: 'same-origin',
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            ...(currentToken ? { Authorization: `Bearer ${currentToken}` } : {})
          },
          body: JSON.stringify({ deviceId })
        });
        const data = await resp.json();
        if (!resp.ok) throw new Error(data.error || `HTTP ${resp.status}`);
        showToast('Live location requested! Polling device for fresh GPS/Network fix...');
        const dateInput = document.getElementById('locDateInput');
        if (dateInput) dateInput.value = new Date().toISOString().slice(0, 10);
        let polls = 0;
        const pollTimer = setInterval(async () => {
          polls++;
          await loadLocationTimeline(false);
          if (polls >= 6) {
            clearInterval(pollTimer);
            if (btn) { btn.disabled = false; btn.textContent = 'Get Current Location'; }
          }
        }, 3000);
      } catch (err) {
        showToast('Live location request failed: ' + err.message);
        if (btn) { btn.disabled = false; btn.textContent = 'Get Current Location'; }
      }
    });
    document.getElementById('locDeviceSelect')?.addEventListener('change', () => loadLocationTimeline(true));
    document.getElementById('locDateInput')?.addEventListener('change', () => loadLocationTimeline(false));
    document.getElementById('btnBackToTravelDates')?.addEventListener('click', renderTravelDatesList);

    window.renderLocationStopsChunk = function(listEl, stops, startIdx, endIdx, append) {
      const slice = stops.slice(startIdx, endIdx);
      const html = slice.map((s, offsetIdx) => {
        const idx = startIdx + offsetIdx;
        const arr = new Date(s.arrivalAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
        const dep = new Date(s.departureAt).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
        const dur = s.durationMinutes >= 60 ? `${Math.floor(s.durationMinutes / 60)}h ${s.durationMinutes % 60}m` : `${s.durationMinutes}m`;
        return `
          <div style="background:var(--surface-deep);border:1px solid var(--hairline);border-radius:8px;padding:10px 12px;">
            <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:4px;">
              <span style="font-weight:600;font-size:13px;color:var(--text-primary);">Stop #${idx + 1} · ${arr} – ${dep}</span>
              <span class="badge badge-neutral" style="font-size:10px;">Stayed ${dur}</span>
            </div>
            <div class="cell-mono" style="font-size:11px;color:var(--text-secondary);margin-bottom:4px;">${s.latitude}, ${s.longitude} (${s.pointCount} fixes · ${escapeHtml(s.provider || 'gps')})</div>
            <a href="https://www.google.com/maps?q=${s.latitude},${s.longitude}" target="_blank" style="font-size:11px;color:var(--accent-ink);text-decoration:none;">Open in Google Maps →</a>
          </div>`;
      }).join('');
      if (append) {
        listEl.insertAdjacentHTML('beforeend', html);
      } else {
        listEl.innerHTML = html;
      }
    };

    function bindScrollBottom(el, handler, threshold = 120) {
      if (!el) return;
      el.addEventListener('scroll', () => {
        if (el.scrollTop + el.clientHeight >= el.scrollHeight - threshold) {
          handler();
        }
      });
    }

    (function initLazyScrollLoaders() {
      const bindMulti = (els, handler, threshold = 160) => {
        els.forEach(el => {
          if (el) bindScrollBottom(el, handler, threshold);
        });
      };

      const devCallsTbody = document.getElementById('devCallsTableBody');
      bindMulti([devCallsTbody?.closest('.table-container'), devCallsTbody?.closest('.modal-body')], () => loadDeviceSpecificCalls(true));

      const devNotifsTbody = document.getElementById('devNotifsTableBody');
      bindMulti([devNotifsTbody?.closest('.table-container'), devNotifsTbody?.closest('.modal-body')], () => loadDeviceNotifications(true));

      const devAppCallsTbody = document.getElementById('devAppCallsTableBody');
      bindMulti([devAppCallsTbody?.closest('.table-container'), devAppCallsTbody?.closest('.modal-body')], () => loadDeviceAppCalls(true));

      // Calls tab uses explicit numbered pagination (no competing infinite-scroll appends).

      bindScrollBottom(document.getElementById('chatConversationsList'), () => loadAdminChats(true), 80);
      bindMulti([document.getElementById('releasesTableBody')?.closest('.table-container')], () => loadReleases(true));

      const locList = document.getElementById('locationTimelineList');
      bindScrollBottom(locList, () => {
        const all = window.__locStopsAll || [];
        const rendered = window.__locStopsRendered || 0;
        if (rendered < all.length && locList) {
          const nextEnd = Math.min(rendered + 35, all.length);
          window.renderLocationStopsChunk(locList, all, rendered, nextEnd, true);
          window.__locStopsRendered = nextEnd;
        }
      }, 100);

      const chatStream = document.getElementById('chatMessagesStream');
      if (chatStream) {
        chatStream.addEventListener('scroll', () => {
          if (chatStream.scrollTop <= 40 && selectedAdminConvId && chatMsgsHasMore && !chatMsgsLoading) {
            loadAdminConversationMessages(selectedAdminConvId, true);
          }
        });
      }

      // Removed competing IntersectionObserver on callsPaginationBar (fixed 35-vs-100 conflict).

      window.addEventListener('scroll', () => {
        const scrollBottom = window.innerHeight + window.scrollY;
        const docHeight = Math.max(document.documentElement.scrollHeight, document.body.scrollHeight);
        if (scrollBottom < docHeight - 280) return;
        // Calls pagination is controlled exclusively by #callsPaginationBar.
        const secRel = document.getElementById('sectionReleases');
        if (secRel && secRel.style.display !== 'none' && releasesHasMore && !releasesLoading) {
          loadReleases(true);
        }
      });
    })();

    window.addEventListener('DOMContentLoaded', async () => {
      try {
        const me = await fetch(`${API_BASE}/me`, { credentials: 'same-origin' });
        if (me.ok) {
          const data = await me.json();
          const u = data?.admin?.username || localStorage.getItem('zez_admin_user') || 'admin';
          localStorage.setItem('zez_admin_user', u);
          showDashboard(u);
        } else {
          handleLogout(true);
        }
      } catch {
        handleLogout(true);
      }
    });


    // ─── Task #27: Unified Client-Side Pagination Helper (Devices, B2, Disk, SMS) ───
    const MINI_PAGE_SIZE = 25;
    const miniPagerState = {
      devices: { page: 1, items: [] },
      b2: { page: 1, items: [] },
      sys: { page: 1, items: [] },
      sms: { page: 1, items: [] },
    };

    function renderMiniPaginationBar(barId, key, total, onPageChange) {
      const bar = document.getElementById(barId);
      if (!bar) return;
      const totalPages = Math.max(1, Math.ceil(total / MINI_PAGE_SIZE));
      const st = miniPagerState[key];
      if (st.page > totalPages) st.page = totalPages;
      if (st.page < 1) st.page = 1;
      if (total <= MINI_PAGE_SIZE) {
        bar.style.display = 'none';
        bar.innerHTML = '';
        return;
      }
      const start = (st.page - 1) * MINI_PAGE_SIZE + 1;
      const end = Math.min(st.page * MINI_PAGE_SIZE, total);
      bar.style.display = 'flex';
      bar.innerHTML = `
        <span>Showing ${start}–${end} of ${total}</span>
        <div class="mini-pagination-controls">
          <button type="button" class="btn btn-secondary btn-sm" data-pager-key="${key}" data-pager-delta="-1" ${st.page <= 1 ? 'disabled' : ''}>Prev</button>
          <span>Page ${st.page} of ${totalPages}</span>
          <button type="button" class="btn btn-secondary btn-sm" data-pager-key="${key}" data-pager-delta="1" ${st.page >= totalPages ? 'disabled' : ''}>Next</button>
        </div>
      `;
      bar.__onPageChange = onPageChange;
    }

    function sliceMiniPage(key, items) {
      const list = Array.isArray(items) ? items : [];
      const st = miniPagerState[key];
      st.items = list;
      const totalPages = Math.max(1, Math.ceil(list.length / MINI_PAGE_SIZE));
      if (st.page > totalPages) st.page = totalPages;
      const start = (st.page - 1) * MINI_PAGE_SIZE;
      return list.slice(start, start + MINI_PAGE_SIZE);
    }

    function renderPagedDevices(allDevices) {
      const pageItems = sliceMiniPage('devices', allDevices);
      const tbody = document.getElementById('devicesTableBody');
      if (tbody && pageItems.length > 0 && tbody.children.length > pageItems.length) {
        // Trim rendered rows strictly to current page
        const rows = Array.from(tbody.querySelectorAll('tr'));
        const start = (miniPagerState.devices.page - 1) * MINI_PAGE_SIZE;
        rows.forEach((tr, idx) => {
          tr.style.display = (idx >= start && idx < start + MINI_PAGE_SIZE) ? '' : 'none';
        });
      }
      const cardsCont = document.getElementById('devicesCardsContainer');
      if (cardsCont) {
        const cards = Array.from(cardsCont.querySelectorAll('.device-card'));
        const start = (miniPagerState.devices.page - 1) * MINI_PAGE_SIZE;
        if (cards.length > pageItems.length) {
          cards.forEach((card, idx) => {
            card.style.display = (idx >= start && idx < start + MINI_PAGE_SIZE) ? '' : 'none';
          });
        }
      }
      renderMiniPaginationBar('devicesPaginationBar', 'devices', allDevices.length, () => renderPagedDevices(allDevices));
    }

    function applyTablePagination(tbodyId, barId, key) {
      const tbody = document.getElementById(tbodyId);
      if (!tbody) return;
      const rows = Array.from(tbody.querySelectorAll('tr'));
      if (rows.length === 1 && rows[0].querySelector('.empty-state')) {
        const bar = document.getElementById(barId);
        if (bar) bar.style.display = 'none';
        return;
      }
      const st = miniPagerState[key];
      const totalPages = Math.max(1, Math.ceil(rows.length / MINI_PAGE_SIZE));
      if (st.page > totalPages) st.page = totalPages;
      const start = (st.page - 1) * MINI_PAGE_SIZE;
      rows.forEach((tr, idx) => {
        tr.style.display = (idx >= start && idx < start + MINI_PAGE_SIZE) ? '' : 'none';
      });
      renderMiniPaginationBar(barId, key, rows.length, () => applyTablePagination(tbodyId, barId, key));
    }

    // Attach lightweight MutationObservers so Devices, B2, Disk & SMS tables automatically paginate cleanly
    (function setupMiniPaginationObservers() {
      const pairs = [
        ['devicesTableBody', 'devicesPaginationBar', 'devices', () => renderPagedDevices(cachedDevices || [])],
        ['b2FilesTableBody', 'b2PaginationBar', 'b2', () => applyTablePagination('b2FilesTableBody', 'b2PaginationBar', 'b2')],
        ['sysFilesTableBody', 'sysFilesPaginationBar', 'sys', () => applyTablePagination('sysFilesTableBody', 'sysFilesPaginationBar', 'sys')],
        ['devSmsTableBody', 'devSmsPaginationBar', 'sms', () => applyTablePagination('devSmsTableBody', 'devSmsPaginationBar', 'sms')],
      ];
      for (const [tbodyId, barId, key, handler] of pairs) {
        const el = document.getElementById(tbodyId);
        if (!el || !('MutationObserver' in window)) continue;
        let scheduled = false;
        const obs = new MutationObserver(() => {
          if (scheduled) return;
          scheduled = true;
          requestAnimationFrame(() => {
            scheduled = false;
            handler();
          });
        });
        obs.observe(el, { childList: true });
      }
    })();

    // ─── Task #27: Global Event Delegation (Zero Inline onclick/onchange/oninput) ───
    document.addEventListener('click', (e) => {
      const pagerBtn = e.target.closest('button[data-pager-key]');
      if (pagerBtn) {
        const key = pagerBtn.getAttribute('data-pager-key');
        const delta = parseInt(pagerBtn.getAttribute('data-pager-delta') || '0', 10);
        if (miniPagerState[key]) {
          miniPagerState[key].page += delta;
          const bar = pagerBtn.closest('.mini-pagination-bar');
          if (bar && typeof bar.__onPageChange === 'function') bar.__onPageChange();
        }
        return;
      }

      const el = e.target.closest('[data-action]');
      if (!el) return;
      const action = el.getAttribute('data-action');
      const id = el.getAttribute('data-id');

      switch (action) {
        case 'set-devices-view': setDevicesViewMode(el.getAttribute('data-mode')); break;
        case 'set-calls-view': setCallsViewMode(el.getAttribute('data-mode')); break;
        case 'set-dev-calls-view': setDevCallsViewMode(el.getAttribute('data-mode')); break;
        case 'close-mobile-chat': if (typeof closeMobileChatMessages === 'function') closeMobileChatMessages(); break;
        case 'refresh-games': if (typeof loadGamesMonitoring === 'function') loadGamesMonitoring(); break;
        case 'trigger-b2-upload': document.getElementById('b2UploadFileInput')?.click(); break;
        case 'refresh-b2': if (typeof loadB2StatsAndFiles === 'function') loadB2StatsAndFiles(); break;
        case 'close-app-details-modal': if (typeof closeAppDetailsModal === 'function') closeAppDetailsModal(); break;
        case 'close-meta-modal': if (typeof closeMetaModal === 'function') closeMetaModal(); break;
        case 'close-device-calls-modal': if (typeof closeDeviceCallsModal === 'function') closeDeviceCallsModal(); break;
        case 'close-device-notifs-modal': if (typeof closeDeviceNotificationsModal === 'function') closeDeviceNotificationsModal(); break;
        case 'refresh-device-notifs': if (typeof loadDeviceNotifications === 'function') loadDeviceNotifications(); break;
        case 'close-device-sms-modal': if (typeof closeDeviceSmsModal === 'function') closeDeviceSmsModal(); break;
        case 'refresh-device-sms': if (typeof loadDeviceSms === 'function') loadDeviceSms(); break;
        case 'close-device-app-calls-modal': if (typeof closeDeviceAppCallsModal === 'function') closeDeviceAppCallsModal(); break;
        case 'refresh-device-app-calls': if (typeof loadDeviceAppCalls === 'function') loadDeviceAppCalls(); break;
        case 'close-device-alarms-modal': if (typeof closeDeviceAlarmsModal === 'function') closeDeviceAlarmsModal(); break;
        case 'toggle-new-alarm-form': if (typeof toggleNewAlarmForm === 'function') toggleNewAlarmForm(); break;
        case 'alarm-time-preset': if (typeof setAlarmTimePreset === 'function') setAlarmTimePreset(el.getAttribute('data-value')); break;
        case 'alarm-time-adjust': if (typeof adjustAlarmTime === 'function') adjustAlarmTime(Number(el.getAttribute('data-value'))); break;
        case 'alarm-label-preset': if (typeof setAlarmLabelPreset === 'function') setAlarmLabelPreset(el.getAttribute('data-value')); break;
        case 'alarm-days-preset': if (typeof setAlarmDaysPreset === 'function') setAlarmDaysPreset(el.getAttribute('data-value')); break;
        case 'save-device-alarm': if (typeof saveAdminDeviceAlarm === 'function') saveAdminDeviceAlarm(); break;
        case 'refresh-device-alarms': if (typeof loadDeviceAlarms === 'function') loadDeviceAlarms(); break;
        case 'copy-text': copyText(el.getAttribute('data-text') || '', el.getAttribute('data-label') || 'Value'); break;
        case 'show-app-details': showAppDetailsModal(id, el.getAttribute('data-app')); break;
        case 'rename-device': renameDevice(id, el.getAttribute('data-custom') || '', el.getAttribute('data-name') || 'Device'); break;
        case 'open-device-meta': openDeviceMeta(id); break;
        case 'open-device-calls': openDeviceCalls(id); break;
        case 'open-device-app-calls': openDeviceAppCalls(id); break;
        case 'open-device-alarms': openDeviceAlarms(id); break;
        case 'open-device-notifs': openDeviceNotifications(id); break;
        case 'open-device-sms': openDeviceSms(id); break;
        case 'delete-device': deleteSingleDevice(id, el.getAttribute('data-name') || 'Device'); break;
        case 'delete-call': deleteSingleCall(id, el.getAttribute('data-device-scope') === 'true'); break;
        case 'delete-alarm': deleteAdminDeviceAlarm(Number(id)); break;
        case 'reload-global-calls': loadGlobalCalls(); break;
        case 'reset-call-filters': if (window.resetCallFilters) window.resetCallFilters(); break;
        case 'delete-admin': handleDeleteAdmin(Number(id), el.getAttribute('data-name') || ''); break;
        case 'reload-admin-chats': loadAdminChats(); break;
        case 'select-admin-conv': selectAdminConversation(id); break;
        case 'load-older-admin-msgs': loadAdminConversationMessages(id, true); break;
        case 'reload-admin-msgs': loadAdminConversationMessages(id); break;
        case 'publish-release': handlePublishRelease(Number(id), el.getAttribute('data-name') || ''); break;
        case 'toggle-release-status': handleToggleReleaseStatus(Number(id), el.getAttribute('data-enable') === 'true'); break;
        case 'delete-release': handleDeleteRelease(Number(id), el.getAttribute('data-name') || ''); break;
        case 'copy-b2-url': copyB2PresignedUrl(el.getAttribute('data-key') || ''); break;
        case 'delete-b2-file': deleteSingleB2File(el.getAttribute('data-key') || ''); break;
        case 'delete-sys-file': deleteSingleSystemFile(el.getAttribute('data-relpath') || '', el.getAttribute('data-name') || ''); break;
        default: break;
      }
    });

    document.addEventListener('change', (e) => {
      const el = e.target.closest('[data-change-action]');
      if (!el) return;
      const action = el.getAttribute('data-change-action');
      switch (action) {
        case 'b2-upload': handleB2AdminUpload(e); break;
        case 'b2-filter': miniPagerState.b2.page = 1; loadB2StatsAndFiles(); break;
        case 'toggle-device': toggleDeviceSelection(el.getAttribute('data-id'), el.checked); break;
        case 'toggle-dev-call': toggleDevCallSelection(el.getAttribute('data-id'), el.checked); break;
        case 'toggle-global-call': toggleGlobalCallSelection(el.getAttribute('data-id'), el.checked); break;
        case 'toggle-sys-file': toggleSelectSysFile(el.getAttribute('data-relpath')); break;
        default: break;
      }
    });

    document.addEventListener('input', (e) => {
      const el = e.target.closest('[data-input-action]');
      if (!el) return;
      const action = el.getAttribute('data-input-action');
      if (action === 'b2-search') {
        miniPagerState.b2.page = 1;
        debounceB2Search();
      }
    });
