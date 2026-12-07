'use strict';
/* FitShoes SPA – JavaScript thuần, gọi REST API tại /api */

// ------------------------------------------------------------------ tiện ích
const $ = (s, el = document) => el.querySelector(s);
const app = $('#app');
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const money = n => new Intl.NumberFormat('vi-VN').format(n ?? 0) + '₫';
const fdate = d => d ? new Date(d).toLocaleString('vi-VN') : '';
const GENDER = { MEN: 'Nam', WOMEN: 'Nữ', UNISEX: 'Unisex' };
const STATUS = { PENDING: 'Chờ thanh toán', PAID: 'Đã thanh toán', PROCESSING: 'Đang xử lý', SHIPPING: 'Đang giao', COMPLETED: 'Hoàn thành', CANCELLED: 'Đã hủy', FAILED: 'Thất bại' };
const store = {
  get(k, d) { try { return JSON.parse(localStorage.getItem(k)) ?? d; } catch { return d; } },
  set(k, v) { localStorage.setItem(k, JSON.stringify(v)); }
};

let token = localStorage.getItem('fs_token');
let user = null;
let config = { googleClientId: '', zaloPayEnabled: false };
let cart = store.get('fs_cart', []);
let afterLogin = null;

function toast(msg, isErr) {
  const t = $('#toast');
  t.textContent = msg;
  t.className = 'toast' + (isErr ? ' err' : '');
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => t.classList.add('hidden'), 3500);
}

async function api(path, { method = 'GET', body, form } = {}) {
  const headers = {};
  if (token) headers.Authorization = 'Bearer ' + token;
  let payload;
  if (form) payload = form;
  else if (body !== undefined) { headers['Content-Type'] = 'application/json'; payload = JSON.stringify(body); }
  let res;
  try { res = await fetch('/api' + path, { method, headers, body: payload }); }
  catch { throw new Error('Không kết nối được máy chủ'); }
  const text = await res.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { /* không phải JSON */ }
  if (!res.ok) {
    if (res.status === 401 && token && path !== '/login') logout(false);
    throw new Error((data && data.message) || ('Lỗi ' + res.status));
  }
  return data;
}

function setSession(res) {
  token = res.token;
  user = res.user;
  localStorage.setItem('fs_token', token);
  renderNav();
}
function logout(redirect = true) {
  token = null; user = null;
  localStorage.removeItem('fs_token');
  renderNav();
  if (redirect) { toast('Đã đăng xuất'); location.hash = '#/'; }
}
function saveCart() { store.set('fs_cart', cart); renderNav(); }
const cartCount = () => cart.reduce((n, c) => n + c.qty, 0);
const img = (url, title, cls = 'img') => url
  ? `<img class="${cls}" src="${esc(url)}" alt="${esc(title)}" loading="lazy">`
  : `<div class="noimg ${cls}">👟</div>`;

function pager(res, fn) {
  if (!res || res.totalPages <= 1) return '';
  return `<div class="pager">
    <button class="btn small sec" ${res.page <= 0 ? 'disabled' : ''} onclick="${fn}(${res.page - 1})">‹ Trước</button>
    <span>Trang ${res.page + 1} / ${res.totalPages}</span>
    <button class="btn small sec" ${res.page + 1 >= res.totalPages ? 'disabled' : ''} onclick="${fn}(${res.page + 1})">Sau ›</button></div>`;
}

// ------------------------------------------------------------------ điều hướng
function renderNav() {
  const admin = user && user.role === 'ADMIN';
  const cur = (location.hash.replace(/^#/, '') || '/').split('/')[1] || '';
  const act = k => (k === cur ? ' class="active"' : '');
  const av = user && (user.avatar
    ? `<img class="nav-avatar" src="${esc(user.avatar)}" alt="" referrerpolicy="no-referrer">`
    : `<span class="nav-avatar">${esc((user.name || '?').trim().charAt(0).toUpperCase())}</span>`);
  $('#nav').innerHTML = `
    <a href="#/"${act('')}>Sản phẩm</a>
    ${user ? `<a href="#/orders"${act('orders')}>Đơn hàng</a>` : ''}
    ${admin ? `<a href="#/admin"${act('admin')}>Quản trị</a>` : ''}
    <a href="#/cart"${act('cart')}>🛒 Giỏ hàng<span class="badge">${cartCount()}</span></a>
    ${user
      ? `<a href="#/profile" class="nav-user${cur === 'profile' ? ' active' : ''}">${av}${esc(user.name)}</a><button class="link" onclick="logout()">Đăng xuất</button>`
      : `<a href="#/login"${act('login')}>Đăng nhập</a><a href="#/register" class="nav-cta">Đăng ký</a>`}`;
}

const routes = [
  [/^\/$/, pageHome],
  [/^\/product\/(\d+)$/, pageProduct],
  [/^\/cart$/, pageCart],
  [/^\/checkout$/, pageCheckout],
  [/^\/login$/, pageLogin],
  [/^\/register$/, pageRegister],
  [/^\/profile$/, pageProfile],
  [/^\/orders$/, pageOrders],
  [/^\/payment-result$/, pagePaymentResult],
  [/^\/admin(?:\/(\w+))?$/, pageAdmin],
];

async function route() {
  const path = location.hash.replace(/^#/, '') || '/';
  for (const [re, fn] of routes) {
    const m = path.match(re);
    if (!m) continue;
    renderNav();
    try { await fn(...m.slice(1)); }
    catch (e) { app.innerHTML = `<div class="card error">${esc(e.message)}</div>`; }
    window.scrollTo(0, 0);
    return;
  }
  app.innerHTML = emptyBox('🧭', 'Không tìm thấy trang', '<a class="btn" href="#/">Về trang chủ</a>');
}

function emptyBox(ico, title, extra = '') {
  return `<div class="card empty"><div class="ico">${ico}</div><h2>${title}</h2>${extra}</div>`;
}
const pct = p => Math.round((1 - p.effectivePrice / p.price) * 100);
const priceHtml = p => `<span class="price">${money(p.effectivePrice)}</span>${p.onSale ? `<span class="old">${money(p.price)}</span>` : ''}`;

function requireLogin(returnTo) {
  if (user) return true;
  afterLogin = returnTo;
  toast('Vui lòng đăng nhập', true);
  location.hash = '#/login';
  return false;
}

// ------------------------------------------------------------------ trang chủ / sản phẩm
const filters = { q: '', category: '', gender: '', size: '', onSale: false, sort: 'newest', page: 0 };

async function pageHome() {
  const cats = await api('/products/categories');
  const sizes = Array.from({ length: 12 }, (_, i) => String(35 + i));
  app.innerHTML = `
    <section class="hero">
      <div class="hero-txt">
        <span class="eyebrow">BỘ SƯU TẬP MỚI</span>
        <h1>Bước chạy nhẹ hơn<br>mỗi ngày.</h1>
        <p>Giày chạy bộ, tập luyện và sneaker chính hãng. Chọn đúng size, giao tận nơi, đổi trả trong 7 ngày.</p>
        <a class="btn lg" href="#/" onclick="document.getElementById('shop').scrollIntoView();return false">Mua ngay →</a>
      </div>
      <div class="hero-img"><img src="/images/products/fitrun-air-1.svg" alt=""></div>
    </section>
    <div class="perks">
      <div class="perk"><span class="ico">🚚</span><div><b>Giao hàng toàn quốc</b><span>Nhận hàng 2–4 ngày</span></div></div>
      <div class="perk"><span class="ico">🔁</span><div><b>Đổi size miễn phí</b><span>Trong vòng 7 ngày</span></div></div>
      <div class="perk"><span class="ico">✅</span><div><b>Chính hãng 100%</b><span>Bảo hành đế 6 tháng</span></div></div>
      <div class="perk"><span class="ico">💳</span><div><b>COD hoặc ZaloPay</b><span>Thanh toán linh hoạt</span></div></div>
    </div>
    <div id="shop" class="page-head"><h1>Sản phẩm</h1></div>
    <div class="chips">${['', ...cats].map(c => `<button class="chip${c === filters.category ? ' active' : ''}" data-cat="${esc(c)}">${c ? esc(c) : 'Tất cả'}</button>`).join('')}</div>
    <div class="filters">
      <div class="search"><input id="f-q" placeholder="Tìm tên giày..." value="${esc(filters.q)}"></div>
      <select id="f-gender"><option value="">Mọi giới tính</option>${Object.entries(GENDER).map(([k, v]) => `<option value="${k}" ${k === filters.gender ? 'selected' : ''}>${v}</option>`).join('')}</select>
      <select id="f-size"><option value="">Mọi size</option>${sizes.map(s => `<option ${s === filters.size ? 'selected' : ''}>${s}</option>`).join('')}</select>
      <label class="check"><input type="checkbox" id="f-sale" ${filters.onSale ? 'checked' : ''}> Đang giảm giá</label>
      <select id="f-sort">
        <option value="newest" ${filters.sort === 'newest' ? 'selected' : ''}>Mới nhất</option>
        <option value="price_asc" ${filters.sort === 'price_asc' ? 'selected' : ''}>Giá tăng dần</option>
        <option value="price_desc" ${filters.sort === 'price_desc' ? 'selected' : ''}>Giá giảm dần</option>
      </select>
    </div>
    <div id="list"></div>`;
  const on = (id, key, get, ev = 'change') => $(id).addEventListener(ev, e => { filters[key] = get(e.target); filters.page = 0; loadList(); });
  let timer;
  $('#f-q').addEventListener('input', e => { clearTimeout(timer); timer = setTimeout(() => { filters.q = e.target.value.trim(); filters.page = 0; loadList(); }, 350); });
  document.querySelectorAll('.chip').forEach(b => b.addEventListener('click', () => {
    document.querySelectorAll('.chip').forEach(x => x.classList.toggle('active', x === b));
    filters.category = b.dataset.cat; filters.page = 0; loadList();
  }));
  on('#f-gender', 'gender', t => t.value);
  on('#f-size', 'size', t => t.value);
  on('#f-sale', 'onSale', t => t.checked);
  on('#f-sort', 'sort', t => t.value);
  await loadList();
}

async function loadList() {
  const p = new URLSearchParams();
  for (const [k, v] of Object.entries(filters)) if (v !== '' && v !== false) p.set(k, v);
  p.set('limit', 12);
  const res = await api('/products?' + p);
  const box = $('#list');
  if (!box) return;
  const total = res.totalElements ?? res.content.length;
  box.innerHTML = res.content.length
    ? `<div class="result-info">${total} sản phẩm</div><div class="grid">${res.content.map(card).join('')}</div>${pager(res, 'gotoHomePage')}`
    : emptyBox('🔎', 'Không có sản phẩm phù hợp', '<p class="muted">Thử bỏ bớt bộ lọc hoặc tìm với từ khóa khác.</p>');
}
window.gotoHomePage = pg => { filters.page = pg; loadList().then(() => $('#shop').scrollIntoView()); };

function card(p) {
  return `<a class="pcard" href="#/product/${p.id}">
    <div class="media">
      ${p.onSale ? `<span class="ribbon">-${pct(p)}%</span>` : ''}
      ${p.totalStock <= 0 ? '<div class="soldout">Hết hàng</div>' : ''}
      ${img(p.imageUrl, p.title)}
    </div>
    <div class="body">
      <div class="pcat">${esc(p.category)} · ${GENDER[p.gender] || esc(p.gender)}</div>
      <div class="pname">${esc(p.title)}</div>
      <div class="pfoot"><div>${priceHtml(p)}</div><span class="go">→</span></div>
    </div></a>`;
}

async function pageProduct(id) {
  const p = await api('/products/' + id);
  let sel = null;
  app.innerHTML = `<div class="crumb"><a href="#/">Sản phẩm</a> / ${esc(p.category)} / ${esc(p.title)}</div>
    <div class="detail">
    <div class="gallery">${img(p.imageUrl, p.title, '')}</div>
    <div>
      <div><span class="tag">${esc(p.category)}</span><span class="tag">${GENDER[p.gender] || esc(p.gender)}</span>${p.onSale ? `<span class="tag sale">Giảm ${pct(p)}%</span>` : ''}</div>
      <h1>${esc(p.title)}</h1>
      <div class="bigprice">${priceHtml(p)}</div>
      <p class="desc">${esc(p.description || '')}</p>
      <label>Chọn kích cỡ (EU)</label>
      <div class="sizes">${p.sizes.map(s => `<button class="size" data-size="${esc(s.size)}" ${s.stock <= 0 ? 'disabled' : ''}>${esc(s.size)}</button>`).join('')}</div>
      <div id="stock" class="muted" style="min-height:1.5em">${p.totalStock <= 0 ? '<span class="error">Sản phẩm tạm hết hàng</span>' : ''}</div>
      <label>Số lượng</label>
      <div class="qty"><button type="button" id="dec">−</button><input id="qty" type="number" min="1" max="20" value="1"><button type="button" id="inc">+</button></div>
      <div class="row" style="margin-top:22px"><button id="add" class="btn lg">Thêm vào giỏ</button><button id="buy" class="btn sec lg">Mua ngay</button></div>
      <div class="assure"><div>🚚 Giao hàng toàn quốc 2–4 ngày</div><div>🔁 Đổi size miễn phí trong 7 ngày</div><div>✅ Cam kết chính hãng</div></div>
    </div></div>`;
  const q = $('#qty');
  $('#dec').onclick = () => { q.value = Math.max(1, (parseInt(q.value, 10) || 1) - 1); };
  $('#inc').onclick = () => { q.value = Math.min(20, (parseInt(q.value, 10) || 0) + 1); };
  document.querySelectorAll('.size').forEach(b => b.addEventListener('click', () => {
    document.querySelectorAll('.size').forEach(x => x.classList.remove('sel'));
    b.classList.add('sel');
    sel = b.dataset.size;
    const s = p.sizes.find(x => x.size === sel);
    $('#stock').textContent = `Còn ${s.stock} đôi`;
  }));
  const add = () => {
    if (!sel) { toast('Vui lòng chọn kích cỡ', true); return false; }
    const qty = parseInt($('#qty').value, 10);
    if (!(qty >= 1 && qty <= 20)) { toast('Số lượng từ 1 đến 20', true); return false; }
    try { addToCart(p, sel, qty); return true; } catch (e) { toast(e.message, true); return false; }
  };
  $('#add').onclick = () => { if (add()) toast('Đã thêm vào giỏ hàng'); };
  $('#buy').onclick = () => { if (add()) location.hash = '#/cart'; };
}

function addToCart(p, size, qty) {
  const stock = (p.sizes.find(s => s.size === size) || {}).stock || 0;
  const ex = cart.find(c => c.productId === p.id && c.size === size);
  const total = (ex ? ex.qty : 0) + qty;
  if (total > stock) throw new Error(`Size ${size} chỉ còn ${stock} đôi`);
  if (ex) { ex.qty = total; ex.price = p.effectivePrice; }
  else cart.push({ productId: p.id, title: p.title, imageUrl: p.imageUrl, size, price: p.effectivePrice, qty });
  saveCart();
}

// ------------------------------------------------------------------ giỏ hàng / thanh toán
function pageCart() {
  if (!cart.length) { app.innerHTML = emptyBox('🛒', 'Giỏ hàng đang trống', '<p class="muted">Hãy chọn cho mình một đôi giày ưng ý.</p><a href="#/" class="btn">Tiếp tục mua sắm</a>'); return; }
  const total = cart.reduce((s, c) => s + c.price * c.qty, 0);
  app.innerHTML = `<div class="page-head"><h1>Giỏ hàng</h1><span class="muted">${cartCount()} sản phẩm</span></div>
    <div class="split"><div class="card">
    ${cart.map((c, i) => `<div class="line">
      <a class="thumb" href="#/product/${c.productId}">${img(c.imageUrl, c.title, '')}</a>
      <div><a href="#/product/${c.productId}" class="pname">${esc(c.title)}</a>
        <div class="line-meta">Size ${esc(c.size)} · ${money(c.price)}</div>
        <div class="qty" style="margin-top:8px"><button type="button" onclick="setQty(${i}, ${c.qty - 1})">−</button><input type="number" min="1" max="20" value="${c.qty}" onchange="setQty(${i}, this.value)"><button type="button" onclick="setQty(${i}, ${c.qty + 1})">+</button></div></div>
      <div class="line-right"><strong>${money(c.price * c.qty)}</strong><button class="btn small ghost" onclick="removeLine(${i})">Xóa</button></div>
    </div>`).join('')}
    </div>
    <div class="card sticky"><h2>Tóm tắt đơn hàng</h2>
      <div class="sum"><span>Tạm tính</span><span>${money(total)}</span></div>
      <div class="sum"><span>Phí vận chuyển</span><span class="ok">Miễn phí</span></div>
      <div class="sum total"><span>Tổng cộng</span><span class="price">${money(total)}</span></div>
      <a class="btn block lg" href="#/checkout" style="margin-top:14px">Tiến hành đặt hàng</a>
      <p class="muted" style="font-size:.82rem;margin-bottom:0">Giá cuối cùng được tính lại theo dữ liệu hiện tại khi đặt hàng.</p>
    </div></div>`;
}
window.setQty = (i, v) => { const q = parseInt(v, 10); if (q >= 1 && q <= 20) cart[i].qty = q; saveCart(); pageCart(); };
window.removeLine = i => { cart.splice(i, 1); saveCart(); pageCart(); };

function pageCheckout() {
  if (!cart.length) { location.hash = '#/cart'; return; }
  if (!requireLogin('#/checkout')) return;
  const total = cart.reduce((s, c) => s + c.price * c.qty, 0);
  app.innerHTML = `<div class="page-head"><h1>Đặt hàng</h1></div><form id="co" class="split">
    <div class="card"><h2>Thông tin giao hàng</h2>
    <div class="fgrid">
      <div><label>Họ tên người nhận</label><input name="receiverName" required maxlength="100" value="${esc(user.name)}" class="full"></div>
      <div><label>Số điện thoại</label><input name="receiverPhone" required maxlength="20" value="${esc(user.phone || '')}" class="full"></div>
    </div>
    <label>Địa chỉ giao hàng</label><input name="shippingAddress" required maxlength="255" value="${esc(user.address || '')}" class="full">
    <label>Ghi chú</label><textarea name="note" maxlength="500" placeholder="Ví dụ: giao giờ hành chính"></textarea>
    <h2 style="margin-top:22px">Phương thức thanh toán</h2>
    <div class="paylist">
      <label class="payopt"><input type="radio" name="method" value="ZALOPAY" ${config.zaloPayEnabled ? 'checked' : 'disabled'}> 💳 ZaloPay (sandbox) ${config.zaloPayEnabled ? '' : '<span class="muted">– chưa cấu hình</span>'}</label>
      <label class="payopt"><input type="radio" name="method" value="COD" ${config.zaloPayEnabled ? '' : 'checked'}> 💵 Thanh toán khi nhận hàng (COD)</label>
    </div></div>
    <div class="card sticky"><h2>Đơn hàng (${cartCount()})</h2>
      ${cart.map(c => `<div class="oitem"><div class="thumb sm">${img(c.imageUrl, c.title, '')}</div>
        <div class="grow"><div>${esc(c.title)}</div><div class="line-meta">Size ${esc(c.size)} × ${c.qty}</div></div><div>${money(c.price * c.qty)}</div></div>`).join('')}
      <div class="sum"><span>Phí vận chuyển</span><span class="ok">Miễn phí</span></div>
      <div class="sum total"><span>Tổng thanh toán</span><span class="price">${money(total)}</span></div>
      <button class="btn block lg" id="co-btn" style="margin-top:14px">Đặt hàng</button>
    </div></form>`;
  $('#co').addEventListener('submit', async e => {
    e.preventDefault();
    const f = new FormData(e.target);
    const body = {
      items: cart.map(c => ({ productId: c.productId, size: c.size, quantity: c.qty })),
      receiverName: f.get('receiverName'), receiverPhone: f.get('receiverPhone'),
      shippingAddress: f.get('shippingAddress'), note: f.get('note')
    };
    const btn = $('#co-btn'); btn.disabled = true;
    try {
      if (f.get('method') === 'ZALOPAY') {
        const res = await api('/pay/zalopay', { method: 'POST', body });
        if (!/^https:\/\//.test(res.orderUrl || '')) throw new Error('ZaloPay trả về liên kết không hợp lệ');
        sessionStorage.setItem('fs_tx', res.transactionId);
        location.href = res.orderUrl;
      } else {
        await api('/orders', { method: 'POST', body });
        cart = []; saveCart();
        toast('Đặt hàng thành công!');
        location.hash = '#/orders';
      }
    } catch (err) { toast(err.message, true); btn.disabled = false; }
  });
}

async function pagePaymentResult() {
  const tx = sessionStorage.getItem('fs_tx');
  if (!tx) { location.hash = '#/orders'; return; }
  if (!requireLogin('#/payment-result')) return;
  app.innerHTML = emptyBox('⏳', 'Đang xác nhận thanh toán…');
  const o = await api('/pay/zalopay/status/' + encodeURIComponent(tx));
  if (o.paid) {
    cart = []; saveCart(); sessionStorage.removeItem('fs_tx');
    app.innerHTML = `<div class="card empty"><div class="ico">✅</div><h1 class="ok">Thanh toán thành công</h1><p>Đơn hàng #${o.id} – ${money(o.amount)}</p><a class="btn" href="#/orders">Xem đơn hàng</a></div>`;
  } else if (o.status === 'PENDING') {
    app.innerHTML = `<div class="card empty"><div class="ico">⏳</div><h1>Đang chờ thanh toán</h1><p>Đơn hàng #${o.id} chưa ghi nhận thanh toán.</p>
      <button class="btn" onclick="route()">Kiểm tra lại</button> <a class="btn sec" href="#/orders">Đơn hàng của tôi</a></div>`;
  } else {
    sessionStorage.removeItem('fs_tx');
    app.innerHTML = `<div class="card empty"><div class="ico">❌</div><h1 class="error">Thanh toán không thành công</h1><p>Đơn hàng #${o.id}: ${STATUS[o.status] || esc(o.status)}.</p><a class="btn" href="#/cart">Quay lại giỏ hàng</a></div>`;
  }
}

// ------------------------------------------------------------------ tài khoản
function finishLogin() {
  const to = afterLogin || '#/';
  afterLogin = null;
  location.hash = to;
  toast('Đăng nhập thành công');
}

function initGoogle(el) {
  if (!config.googleClientId || !el) return;
  const render = () => {
    google.accounts.id.initialize({
      client_id: config.googleClientId,
      callback: async r => {
        try { setSession(await api('/login-google', { method: 'POST', body: { credential: r.credential } })); finishLogin(); }
        catch (e) { toast(e.message, true); }
      }
    });
    google.accounts.id.renderButton(el, { theme: 'outline', size: 'large' });
  };
  if (window.google && window.google.accounts) render();
  else {
    const s = document.createElement('script');
    s.src = 'https://accounts.google.com/gsi/client'; s.async = true; s.onload = render;
    document.head.appendChild(s);
  }
}

function pageLogin() {
  app.innerHTML = `<div class="card auth"><h1>Chào mừng trở lại 👋</h1><p class="sub">Đăng nhập để đặt hàng và theo dõi đơn</p><form id="f">
    <label>Email</label><input name="email" type="email" required class="full" placeholder="ban@email.com">
    <label>Mật khẩu</label><input name="password" type="password" required class="full" placeholder="••••••">
    <p><button class="btn block lg">Đăng nhập</button></p></form>
    ${config.googleClientId ? '<div class="divider">hoặc</div>' : ''}<div id="g" style="display:flex;justify-content:center"></div>
    <p class="muted" style="text-align:center">Chưa có tài khoản? <a href="#/register" class="price">Đăng ký ngay</a></p></div>`;
  $('#f').addEventListener('submit', async e => {
    e.preventDefault();
    const f = new FormData(e.target);
    try { setSession(await api('/login', { method: 'POST', body: { email: f.get('email'), password: f.get('password') } })); finishLogin(); }
    catch (err) { toast(err.message, true); }
  });
  initGoogle($('#g'));
}

function pageRegister() {
  app.innerHTML = `<div class="card auth"><h1>Tạo tài khoản</h1><p class="sub">Mua sắm nhanh hơn, theo dõi đơn dễ dàng</p><form id="f">
    <label>Họ tên</label><input name="name" required maxlength="100" class="full">
    <label>Email</label><input name="email" type="email" required class="full">
    <label>Mật khẩu (tối thiểu 6 ký tự)</label><input name="password" type="password" minlength="6" required class="full">
    <div class="fgrid"><div><label>Số điện thoại (tùy chọn)</label><input name="phone" maxlength="20" class="full"></div>
    <div><label>Địa chỉ (tùy chọn)</label><input name="address" maxlength="255" class="full"></div></div>
    <p><button class="btn block lg">Tạo tài khoản</button></p></form>
    ${config.googleClientId ? '<div class="divider">hoặc</div>' : ''}<div id="g" style="display:flex;justify-content:center"></div>
    <p class="muted" style="text-align:center">Đã có tài khoản? <a href="#/login" class="price">Đăng nhập</a></p></div>`;
  $('#f').addEventListener('submit', async e => {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.target));
    try { setSession(await api('/register', { method: 'POST', body })); finishLogin(); }
    catch (err) { toast(err.message, true); }
  });
  initGoogle($('#g'));
}

function pageProfile() {
  if (!requireLogin('#/profile')) return;
  app.innerHTML = `<div class="page-head"><h1>Hồ sơ của tôi</h1></div><div class="split side">
    <div class="card" style="text-align:center">${user.avatar ? `<img class="avatar" src="${esc(user.avatar)}" alt="avatar" referrerpolicy="no-referrer">` : '<div class="avatar noimg">👤</div>'}
      <h2 style="margin-bottom:2px">${esc(user.name)}</h2><div class="muted" style="font-size:.9rem;word-break:break-all">${esc(user.email)}</div>
      <p><label class="upload btn small ghost" style="margin:0">📷 Đổi ảnh đại diện<input type="file" id="av" accept="image/*"></label></p>
      <a class="btn small sec" href="#/orders">Xem đơn hàng</a></div>
    <form id="f" class="card">
      <h2>Thông tin cá nhân</h2>
      <div class="fgrid">
        <div><label>Họ tên</label><input name="name" value="${esc(user.name)}" maxlength="100" class="full"></div>
        <div><label>Số điện thoại</label><input name="phone" value="${esc(user.phone || '')}" maxlength="20" class="full"></div>
      </div>
      <label>Địa chỉ</label><input name="address" value="${esc(user.address || '')}" maxlength="255" class="full">
      <h2 style="margin-top:22px">Đổi mật khẩu</h2>
      <div class="fgrid">
        <div><label>Mật khẩu hiện tại</label><input name="currentPassword" type="password" class="full"></div>
        <div><label>Mật khẩu mới</label><input name="newPassword" type="password" minlength="6" class="full"></div>
      </div>
      <p style="margin-bottom:0"><button class="btn">Lưu thay đổi</button></p></form></div>`;
  $('#f').addEventListener('submit', async e => {
    e.preventDefault();
    const body = Object.fromEntries(new FormData(e.target));
    if (!body.newPassword) { delete body.newPassword; delete body.currentPassword; }
    try { user = await api('/profile', { method: 'PUT', body }); renderNav(); toast('Đã cập nhật hồ sơ'); pageProfile(); }
    catch (err) { toast(err.message, true); }
  });
  $('#av').addEventListener('change', async e => {
    const file = e.target.files[0]; if (!file) return;
    const form = new FormData(); form.append('file', file);
    try { user = await api('/profile/avatar', { method: 'POST', form }); renderNav(); toast('Đã cập nhật ảnh đại diện'); pageProfile(); }
    catch (err) { toast(err.message, true); }
  });
}

// ------------------------------------------------------------------ đơn hàng của tôi
async function pageOrders() {
  if (!requireLogin('#/orders')) return;
  const res = await api(`/orders/user/${user.id}?limit=50`);
  if (!res.content.length) { app.innerHTML = emptyBox('📦', 'Bạn chưa có đơn hàng nào', '<a href="#/" class="btn">Mua sắm ngay</a>'); return; }
  app.innerHTML = `<div class="page-head"><h1>Đơn hàng của tôi</h1><span class="muted">${res.content.length} đơn</span></div>` + res.content.map(o => `
    <div class="card"><div class="ohead">
      <div><strong>Đơn #${o.id}</strong> <span class="muted" style="font-size:.88rem">· ${fdate(o.createdAt)} · ${o.paymentMethod === 'COD' ? 'COD' : 'ZaloPay'}${o.paid ? ' · đã thanh toán' : ''}</span></div>
      <span class="status ${esc(o.status)}">${STATUS[o.status] || esc(o.status)}</span></div>
      ${o.items.map(i => `<div class="oitem"><div class="thumb sm">${img(i.imageUrl, i.title, '')}</div>
        <div class="grow"><div>${esc(i.title)}</div><div class="line-meta">Size ${esc(i.size)} × ${i.quantity}</div></div><div>${money(i.unitPrice * i.quantity)}</div></div>`).join('')}
      <div class="ofoot"><div class="muted" style="font-size:.88rem">📍 ${esc(o.receiverName)} – ${esc(o.receiverPhone)} – ${esc(o.shippingAddress)}</div>
      <div class="row"><span>Tổng: <strong class="price">${money(o.amount)}</strong></span>
      ${(o.status === 'PENDING' || (o.status === 'PROCESSING' && !o.paid)) ? `<button class="btn small danger" onclick="cancelOrder(${o.id})">Hủy đơn</button>` : ''}</div></div></div>`).join('');
}
window.cancelOrder = async id => {
  if (!confirm('Bạn chắc chắn muốn hủy đơn này?')) return;
  try { await api(`/orders/${id}/cancel`, { method: 'POST' }); toast('Đã hủy đơn'); pageOrders(); }
  catch (e) { toast(e.message, true); }
};

// ------------------------------------------------------------------ quản trị
let adminLoader = null;
window.goAdminPage = pg => adminLoader && adminLoader(pg);

function pageAdmin(tab = 'products') {
  if (!requireLogin('#/admin')) return;
  if (user.role !== 'ADMIN') { app.innerHTML = '<div class="card empty"><div class="ico">🔒</div><h2 class="error">Bạn không có quyền truy cập trang quản trị.</h2></div>'; return; }
  const tabs = { products: 'Sản phẩm', orders: 'Đơn hàng', users: 'Người dùng', revenue: 'Doanh thu', logs: 'Nhật ký' };
  if (!tabs[tab]) tab = 'products';
  app.innerHTML = `<div class="page-head"><h1>Quản trị</h1></div><div class="tabs">${Object.entries(tabs).map(([k, v]) => `<a href="#/admin/${k}" class="${k === tab ? 'active' : ''}">${v}</a>`).join('')}</div><div id="abox"></div>`;
  const loaders = { products: adminProducts, orders: adminOrders, users: adminUsers, revenue: adminRevenue, logs: adminLogs };
  adminLoader = pg => loaders[tab]($('#abox'), pg || 0).catch(e => toast(e.message, true));
  return loaders[tab]($('#abox'), 0);
}

async function adminProducts(box, page = 0) {
  const res = await api(`/products?limit=15&page=${page}`);
  box.innerHTML = `<div class="row" style="margin-bottom:12px"><button class="btn" onclick="editProduct()">+ Thêm sản phẩm</button></div>
    <div class="card scroll"><table><tr><th>ID</th><th></th><th>Sản phẩm</th><th>Danh mục</th><th>Giới tính</th><th>Giá</th><th>Tồn kho</th><th></th></tr>
    ${res.content.map(p => `<tr><td>${p.id}</td><td><div class="thumb sm">${img(p.imageUrl, p.title, '')}</div></td><td><strong>${esc(p.title)}</strong></td><td>${esc(p.category)}</td><td>${GENDER[p.gender] || esc(p.gender)}</td>
      <td>${money(p.effectivePrice)}${p.onSale ? `<span class="old">${money(p.price)}</span>` : ''}</td>
      <td title="${esc(p.sizes.map(s => s.size + ':' + s.stock).join(', '))}">${p.totalStock}</td>
      <td style="white-space:nowrap"><button class="btn small" onclick="editProduct(${p.id})">Sửa</button>
      <button class="btn small sec" onclick="discountProduct(${p.id})">Giảm giá</button>
      <button class="btn small danger" onclick="deleteProduct(${p.id})">Xóa</button></td></tr>`).join('')}
    </table></div>${pager(res, 'goAdminPage')}`;
}

function dialog() {
  let d = $('#dlg');
  if (!d) { d = document.createElement('dialog'); d.id = 'dlg'; document.body.appendChild(d); }
  return d;
}

window.editProduct = async id => {
  const p = id ? await api('/products/' + id) : { title: '', description: '', price: '', salePrice: null, category: '', gender: 'UNISEX', imageUrl: '', sizes: [] };
  const sizesText = p.sizes.map(s => `${s.size}:${s.stock}`).join(', ');
  const d = dialog();
  d.innerHTML = `<h2>${id ? 'Sửa' : 'Thêm'} sản phẩm</h2><form id="pf">
    <label>Tên sản phẩm</label><input name="title" required maxlength="200" value="${esc(p.title)}" style="width:100%">
    <label>Mô tả</label><textarea name="description" maxlength="4000">${esc(p.description || '')}</textarea>
    <div class="row"><div><label>Giá (VND)</label><input name="price" type="number" min="1" required value="${p.price}"></div>
    <div><label>Giá khuyến mãi (tùy chọn)</label><input name="salePrice" type="number" min="1" value="${p.salePrice ?? ''}"></div></div>
    <div class="row"><div><label>Danh mục</label><input name="category" required maxlength="50" value="${esc(p.category)}"></div>
    <div><label>Giới tính</label><select name="gender">${Object.entries(GENDER).map(([k, v]) => `<option value="${k}" ${k === p.gender ? 'selected' : ''}>${v}</option>`).join('')}</select></div></div>
    <label>Kích cỡ và tồn kho (định dạng size:số lượng, cách nhau bằng dấu phẩy)</label>
    <input name="sizes" required value="${esc(sizesText)}" placeholder="38:10, 39:5, 40:8" style="width:100%">
    <label>Ảnh sản phẩm</label>
    <div class="row"><input type="hidden" name="imageUrl" id="imgurl" value="${esc(p.imageUrl || '')}">
    <input type="file" id="imgfile" accept="image/*"><span id="imgprev">${p.imageUrl ? `<img src="${esc(p.imageUrl)}" style="height:50px;border-radius:6px">` : ''}</span></div>
    <p class="row" style="justify-content:flex-end"><button type="button" class="btn sec" onclick="dialog_close()">Hủy</button><button class="btn">Lưu</button></p></form>`;
  d.showModal();
  $('#imgfile').addEventListener('change', async e => {
    const file = e.target.files[0]; if (!file) return;
    const form = new FormData(); form.append('file', file);
    try {
      const r = await api('/admin/uploads', { method: 'POST', form });
      $('#imgurl').value = r.url;
      $('#imgprev').innerHTML = `<img src="${esc(r.url)}" style="height:50px;border-radius:6px">`;
    } catch (err) { toast(err.message, true); }
  });
  $('#pf').addEventListener('submit', async e => {
    e.preventDefault();
    const f = Object.fromEntries(new FormData(e.target));
    let sizes;
    try {
      sizes = f.sizes.split(',').map(x => x.trim()).filter(Boolean).map(x => {
        const [size, stock] = x.split(':').map(t => t.trim());
        if (!size || !/^\d+$/.test(stock || '')) throw new Error('Kích cỡ sai định dạng: "' + x + '"');
        return { size, stock: parseInt(stock, 10) };
      });
    } catch (err) { toast(err.message, true); return; }
    const body = {
      title: f.title, description: f.description, price: Number(f.price),
      salePrice: f.salePrice ? Number(f.salePrice) : null,
      category: f.category, gender: f.gender, imageUrl: f.imageUrl || null, sizes
    };
    try {
      await api(id ? '/admin/products/' + id : '/admin/products', { method: id ? 'PUT' : 'POST', body });
      d.close(); toast('Đã lưu sản phẩm'); adminLoader && adminLoader(0);
    } catch (err) { toast(err.message, true); }
  });
};
window.dialog_close = () => dialog().close();

window.discountProduct = async id => {
  const v = prompt('Nhập % giảm giá (0 để bỏ giảm giá, tối đa 90):', '10');
  if (v === null) return;
  try { await api(`/admin/products/${id}/discount`, { method: 'PUT', body: { percent: parseInt(v, 10) } }); toast('Đã cập nhật giá'); adminLoader(0); }
  catch (e) { toast(e.message, true); }
};
window.deleteProduct = async id => {
  if (!confirm('Xóa sản phẩm này?')) return;
  try { await api('/admin/products/' + id, { method: 'DELETE' }); toast('Đã xóa'); adminLoader(0); }
  catch (e) { toast(e.message, true); }
};

let orderFilter = '';
async function adminOrders(box, page = 0) {
  const res = await api(`/admin/orders?limit=15&page=${page}${orderFilter ? '&status=' + orderFilter : ''}`);
  box.innerHTML = `<div class="row" style="margin-bottom:12px"><select id="of"><option value="">Tất cả trạng thái</option>
    ${Object.entries(STATUS).map(([k, v]) => `<option value="${k}" ${k === orderFilter ? 'selected' : ''}>${v}</option>`).join('')}</select></div>
    <div class="card scroll"><table><tr><th>Mã</th><th>Khách hàng</th><th>Sản phẩm</th><th>Tổng tiền</th><th>Thanh toán</th><th>Ngày</th><th>Trạng thái</th></tr>
    ${res.content.map(o => `<tr><td>#${o.id}</td><td>${esc(o.userName)}<br><span class="muted">${esc(o.userEmail)}</span></td>
      <td>${o.items.map(i => `${esc(i.title)} (${esc(i.size)}) x${i.quantity}`).join('<br>')}</td><td>${money(o.amount)}</td>
      <td>${o.paymentMethod}${o.paid ? ' ✔' : ''}</td><td>${fdate(o.createdAt)}</td>
      <td><select onchange="setOrderStatus(${o.id}, this.value)">${Object.entries(STATUS).filter(([k]) => k !== 'PENDING' || o.status === 'PENDING').map(([k, v]) => `<option value="${k}" ${k === o.status ? 'selected' : ''}>${v}</option>`).join('')}</select></td></tr>`).join('')}
    </table></div>${pager(res, 'goAdminPage')}`;
  $('#of').addEventListener('change', e => { orderFilter = e.target.value; adminOrders(box, 0); });
}
window.setOrderStatus = async (id, status) => {
  try { await api(`/admin/orders/${id}/status`, { method: 'PUT', body: { status } }); toast('Đã cập nhật trạng thái'); }
  catch (e) { toast(e.message, true); }
  adminLoader(0);
};

async function adminUsers(box, page = 0) {
  const res = await api(`/admin/users?limit=15&page=${page}`);
  box.innerHTML = `<div class="card scroll"><table><tr><th>ID</th><th>Họ tên</th><th>Email</th><th>SĐT</th><th>Ngày tạo</th><th>Vai trò</th><th></th></tr>
    ${res.content.map(u => `<tr><td>${u.id}</td><td>${esc(u.name)}</td><td>${esc(u.email)}</td><td>${esc(u.phone || '')}</td><td>${fdate(u.createdAt)}</td>
      <td><select onchange="setRole(${u.id}, this.value)"><option ${u.role === 'USER' ? 'selected' : ''}>USER</option><option ${u.role === 'ADMIN' ? 'selected' : ''}>ADMIN</option></select></td>
      <td><button class="btn small danger" onclick="deleteUser(${u.id})">Xóa</button></td></tr>`).join('')}
    </table></div>${pager(res, 'goAdminPage')}`;
}
window.setRole = async (id, role) => {
  try { await api(`/admin/users/${id}/role`, { method: 'PUT', body: { role } }); toast('Đã đổi vai trò'); }
  catch (e) { toast(e.message, true); }
  adminLoader(0);
};
window.deleteUser = async id => {
  if (!confirm('Xóa người dùng này?')) return;
  try { await api('/admin/users/' + id, { method: 'DELETE' }); toast('Đã xóa'); adminLoader(0); }
  catch (e) { toast(e.message, true); }
};

async function adminRevenue(box) {
  const r = await api('/admin/revenue');
  const bars = (list, unit) => {
    const max = Math.max(1, ...list.map(x => x.revenue));
    return `<div class="bars">${list.map(x => `<div class="bar" style="height:${Math.max(2, x.revenue / max * 100)}%" data-tip="${esc(x.label)}: ${money(x.revenue)} (${x.orders} đơn)"></div>`).join('')}</div><div class="muted">${unit}</div>`;
  };
  box.innerHTML = `<div class="stats">
      <div class="stat"><span class="muted">Tổng doanh thu</span><b>${money(r.totalRevenue)}</b></div>
      <div class="stat"><span class="muted">Đơn đã thu tiền</span><b>${r.paidOrders}</b></div>
      <div class="stat"><span class="muted">Tổng số đơn</span><b>${r.totalOrders}</b></div></div>
    <div class="card"><h3>Theo trạng thái</h3>${Object.entries(r.ordersByStatus).map(([k, v]) => `<span class="status ${k}" style="margin-right:6px">${STATUS[k]}: ${v}</span>`).join('')}</div>
    <div class="card"><h3>Doanh thu 30 ngày gần nhất</h3>${bars(r.daily, 'Mỗi cột là một ngày – rê chuột để xem chi tiết')}</div>
    <div class="card"><h3>Doanh thu 12 tháng gần nhất</h3>${bars(r.monthly, 'Mỗi cột là một tháng')}</div>`;
}

let logType = '';
async function adminLogs(box, page = 0) {
  const res = await api(`/admin/logs?limit=30&page=${page}${logType ? '&type=' + logType : ''}`);
  box.innerHTML = `<div class="row" style="margin-bottom:12px"><select id="lt"><option value="">Tất cả loại</option>
    ${['AUTH', 'ADMIN', 'ORDER', 'PAYMENT'].map(t => `<option ${t === logType ? 'selected' : ''}>${t}</option>`).join('')}</select></div>
    <div class="card scroll"><table><tr><th>Thời gian</th><th>Loại</th><th>Hành động</th><th>Người dùng</th><th>Chi tiết</th></tr>
    ${res.content.map(l => `<tr><td>${fdate(l.timestamp)}</td><td>${esc(l.type)}</td><td>${esc(l.action)}</td><td>${esc(l.userEmail || '')}</td><td>${esc(l.metadata || '')}</td></tr>`).join('')}
    </table></div>${pager(res, 'goAdminPage')}`;
  $('#lt').addEventListener('change', e => { logType = e.target.value; adminLogs(box, 0); });
}

// ------------------------------------------------------------------ chatbot
const chatKey = localStorage.getItem('fs_chat') || (() => {
  const k = 'web-' + Math.random().toString(36).slice(2) + Date.now().toString(36);
  localStorage.setItem('fs_chat', k); return k;
})();

function chatAdd(text, who) {
  const d = document.createElement('div');
  d.className = 'msg ' + who;
  d.textContent = text;           // textContent: không chèn HTML từ phản hồi
  $('#chat-log').appendChild(d);
  $('#chat-log').scrollTop = 1e9;
  return d;
}
$('#chat-toggle').onclick = () => {
  const p = $('#chat-panel');
  p.classList.toggle('hidden');
  if (!p.classList.contains('hidden') && !$('#chat-log').children.length)
    chatAdd('Xin chào! Mình có thể tư vấn giày, giá, size cho bạn. / Hi! Ask me about our shoes.', 'bot');
};
$('#chat-close').onclick = () => $('#chat-panel').classList.add('hidden');
$('#chat-form').addEventListener('submit', async e => {
  e.preventDefault();
  const input = $('#chat-input');
  const message = input.value.trim();
  if (!message) return;
  input.value = '';
  chatAdd(message, 'user');
  const wait = chatAdd('…', 'bot');
  try {
    const r = await api('/chat', { method: 'POST', body: { message, userId: chatKey } });
    wait.textContent = r.reply;
  } catch (err) { wait.textContent = 'Xin lỗi, hiện không trả lời được: ' + err.message; }
  $('#chat-log').scrollTop = 1e9;
});

// ------------------------------------------------------------------ khởi động
async function init() {
  try { config = await api('/config'); } catch { /* dùng mặc định */ }
  if (token) {
    try { user = await api('/me'); } catch { token = null; localStorage.removeItem('fs_token'); }
  }
  // ZaloPay chuyển hướng về với ?apptransid=... trước dấu #
  const tx = new URLSearchParams(location.search).get('apptransid');
  if (tx) {
    sessionStorage.setItem('fs_tx', tx);
    history.replaceState(null, '', location.pathname + '#/payment-result');
  }
  renderNav();
  window.addEventListener('hashchange', route);
  route();
}
window.logout = logout;
window.route = route;
init();
