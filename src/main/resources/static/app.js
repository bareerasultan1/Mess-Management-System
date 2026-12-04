'use strict';
const byId = id => document.getElementById(id);
const el = (tag, text) => Object.assign(document.createElement(tag), {textContent:text ?? ''});
const values = form => Object.fromEntries(new FormData(form));
let session, staff, student, admin;
const pages = {menu:0,cases:0};
let weeklyMenu=false;
let menuRequest=0, menuSnapshot='';
let caseRequest=0, caseSnapshot='';
let trackingRef='', trackingRequest=0;
const mealNames={BREAKFAST:'Breakfast',LUNCH:'Lunch',DINNER:'Dinner'};
const campusTime={timeZone:'Asia/Karachi',hour:'2-digit',minute:'2-digit'};
function dateOffset(day, days) {
  const date=new Date(day+'T00:00:00Z');
  date.setUTCDate(date.getUTCDate()+days);
  return date.toISOString().slice(0,10);
}
function dayLabel(day, options) {
  return new Date(day+'T00:00:00Z').toLocaleDateString(undefined,{...options,timeZone:'UTC'});
}
function say(message, error=false) {
  const box=byId(session && !session.name?'authNotice':'notice');
  box.textContent=message; box.hidden=!message; box.classList.toggle('error',error);
  if(message) box.focus();
}
async function api(path, method='GET', data) {
  const headers={Accept:'application/json'};
  if(data !== undefined) headers['Content-Type']='application/json';
  if(session) headers['X-CSRF-TOKEN']=session.csrf;
  const response=await fetch('/api/'+path,{method,headers,cache:'no-store',body:data===undefined?undefined:JSON.stringify(data)});
  const raw=await response.text();
  let result; try {result=raw?JSON.parse(raw):null;} catch {result=null;}
  if(!response.ok) throw Error(result?.message || (response.status===403?'Access denied. Sign in again if your session expired.':'Request failed ('+response.status+').'));
  return result;
}
function action(message, job) {
  return async event => {
    event?.preventDefault();
    const control=event?.submitter || event?.currentTarget;
    if(control instanceof HTMLButtonElement) control.disabled=true;
    try {await job(); if(message) say(message);}
    catch(err){say(err.message,true);}
    finally {if(control instanceof HTMLButtonElement) control.disabled=false;}
  };
}
function button(text,job,message) {
  const b=el('button',text); b.type='button'; b.addEventListener('click',action(message,job)); return b;
}
function field(title,control) {const label=el('label',title);label.append(control);return label;}
function form(id,message,job) {
  const f=byId(id); f.addEventListener('submit',action(message,()=>job(values(f),f)));
}
function list(id,rows,key,load,render,empty) {
  const box=byId(id);box.replaceChildren();
  if(!rows.length) box.append(el('p',empty));
  for(const row of rows) box.append(render(row));
  const nav=el('nav');nav.setAttribute('aria-label',key+' pages');
  const pageBy=async step=>{pages[key]+=step;try {await load();}catch(err){pages[key]-=step;throw err;}};
  const prev=button('Previous',()=>pageBy(-1)),next=button('Next',()=>pageBy(1));
  prev.disabled=pages[key]===0;next.disabled=rows.length<20;
  nav.append(prev,el('span','Page '+(pages[key]+1)),next);box.append(nav);
}
async function menuList() {
  const query=new URLSearchParams(values(byId('filter')));
  for(const key of ['day','meal']) if(!query.get(key)) query.delete(key);
  query.set('page',pages.menu);
  const menuPath=(admin?'admin':'staff')+'/menus';
  const rows=await api(menuPath+'?'+query);
  list('menuList',rows,'menu',menuList,m=>{
    const card=el('article');
    card.append(el('strong',m.day+' · '+m.meal+(m.special?' · Special meal':'')),el('p',m.dishes));
    if(staff||admin) {
      card.append(el('p',(m.published?'Published':'Draft')+' · Version '+m.version));
      const edit=el('form'), dishes=el('input'), special=el('input');
      dishes.required=true;dishes.maxLength=500;dishes.value=m.dishes;
      special.type='checkbox';special.checked=m.special;
      edit.append(field('Dishes',dishes),field('Special meal',special),el('button','Save changes'));
      edit.onsubmit=action(m.published?'Published menu updated.':'Draft updated. Use Publish to show it to students.',async()=>{await api(menuPath+'/'+m.id,'PUT',{version:m.version,dishes:dishes.value,special:special.checked});await refreshMenus();});
      card.append(edit);
      if(!m.published) card.append(button('Publish',async()=>{
        await api(menuPath+'/'+m.id+'/publish','POST',{version:m.version});
        await refreshMenus();say('Menu published.');
      }));
    }
    return card;
  },'No menus match this date and meal.');
}
async function dailyMenus() {
  const request=++menuRequest;
  const selectedDay=byId('browseMenuDay').value;
  const today=new Intl.DateTimeFormat('sv-SE',{timeZone:campusTime.timeZone}).format(new Date());
  const anchor=selectedDay||today;
  const weekday=new Date(anchor+'T00:00:00Z').getUTCDay();
  const monday=dateOffset(anchor,-((weekday+6)%7));
  const dates=weeklyMenu
    ? Array.from({length:7},(_,index)=>dateOffset(monday,index))
    : selectedDay?[selectedDay]:[today,dateOffset(today,1)];
  const path=staff?'staff/menus/published':'student/menus';
  const menus=await Promise.all(dates.map(date=>api(path+'?day='+date)));
  if(request!==menuRequest) return;
  const snapshot=JSON.stringify([weeklyMenu,selectedDay,dates,menus]);
  if(snapshot===menuSnapshot) return;
  menuSnapshot=snapshot;
  byId('weeklyMenu').textContent=weeklyMenu?'Show daily menu':'See weekly menu';
  byId('weeklyMenu').setAttribute('aria-expanded',String(weeklyMenu));
  if(weeklyMenu) {
    renderWeeklyMenu(dates,menus);
    return;
  }
  const cards=menus.map((items,index)=>{
    const date=dates[index], group=el('div'), card=el('article');
    group.append(el('h3',selectedDay?'Menu for selected date':index===0?'Today’s menu':index===1?'Tomorrow’s menu':dayLabel(date,{weekday:'long',day:'numeric',month:'short'})));
    card.append(el('h4',dayLabel(date,{weekday:'long',day:'numeric',month:'short'})));
    for(const [meal,title] of Object.entries(mealNames)) {
      const item=items.find(row=>row.meal===meal);
      const line=el('div');line.className='meal-row';
      const dishes=el('div');
      dishes.append(el('p',item?item.dishes:'No menu published'));
      if(item && item.day!==date) dishes.append(el('small','Repeats '+dayLabel(item.day,{day:'numeric',month:'short'})));
      if(student&&item) {
        const score=el('select');for(let i=1;i<=5;i++) score.append(el('option',String(i)));
        score.value='3';
        const rating=el('div');rating.className='menu-rating';
        rating.append(field('Rate '+title,score),button('Submit rating',()=>api('student/ratings','POST',{menu:item.id,score:Number(score.value)}),'Anonymous rating saved.'));
        dishes.append(rating);
      }
      line.append(el('strong',title),dishes);card.append(line);
    }
    group.append(card);return group;
  });
  byId('menuDays').replaceChildren(...cards);
}

function renderWeeklyMenu(dates,menus) {
  const wrapper=el('div');
  wrapper.className='table-scroll weekly-menu-table';
  const table=el('table');
  const caption=el('caption','Week of '+dayLabel(dates[0],{day:'numeric',month:'long',year:'numeric'}));
  const headings=el('tr');
  for(const title of ['Day',...Object.values(mealNames)]) {
    const heading=el('th',title);
    heading.scope='col';
    headings.append(heading);
  }
  const head=el('thead'), body=el('tbody');
  head.append(headings);
  dates.forEach((date,index)=>{
    const row=el('tr');
    const day=el('th',dayLabel(date,{weekday:'long',day:'numeric',month:'short'}));
    day.scope='row';
    row.append(day);
    for(const meal of Object.keys(mealNames)) {
      const item=menus[index].find(entry=>entry.meal===meal);
      const cell=el('td',item?item.dishes:'—');
      if(item && item.day!==date) cell.append(el('small','Repeats '+dayLabel(item.day,{day:'numeric',month:'short'})));
      row.append(cell);
    }
    body.append(row);
  });
  table.append(caption,head,body);
  wrapper.append(table);
  byId('menuDays').replaceChildren(wrapper);
}
async function refreshMenus() {
  await Promise.all([...(staff||admin?[menuList()]:[]),...(staff||student?[dailyMenus()]:[])]);
}
async function importMenuFile(file) {
  if (!file||file.size>100000) throw Error('Choose a CSV file smaller than 100 KB.');
  const source=(await file.text()).replace(/^\uFEFF/,'');
  const rows=[];
  let row=[], item='', quoted=false;
  for(let i=0;i<source.length;i++) {
    const character=source[i];
    if(character==='"') {
      if(quoted&&source[i+1]==='"') { item+='"';i++; }
      else quoted=!quoted;
    } else if(!quoted&&character===',') {
      row.push(item.trim());item='';
    } else if(!quoted&&character==='\n') {
      row.push(item.trim());rows.push(row);row=[];item='';
    } else item+=character;
  }
  if(quoted) throw Error('Close the quoted field in your CSV.');
  if(row.length||item.trim()) rows.push([...row,item.trim()]);
  const [header,...body]=rows.filter(fields=>fields.some(Boolean));
  if(!header||header.map(value=>value.toLowerCase()).join(',')!=='day,meal,dishes') {
    throw Error('Use the CSV template with day, meal, and dishes columns.');
  }
  if(body.some(columns=>columns.length!==3)) throw Error('Each row needs a date, meal, and dishes. Quote dishes containing commas.');
  const rowsToPublish=body.map(([day,meal,dishes])=>({day,meal:meal.toUpperCase(),dishes,special:false}));
  return api((admin?'admin':'staff')+'/menus/import','POST',rowsToPublish);
}
const dismissedNotices=new Set();
let noticeSnapshot='';
let noticeRequest=0;
async function accountNotices() {
  const request=++noticeRequest;
  const notices=(await api('account/notices')).filter(notice=>!dismissedNotices.has(notice.id));
  if(request!==noticeRequest) return;
  const snapshot=JSON.stringify(notices);
  if(snapshot===noticeSnapshot) return;
  noticeSnapshot=snapshot;
  const panel=byId('accountNotices');
  panel.replaceChildren(...notices.map(notice=>{
    const row=el('div');
    row.append(el('p',notice.summary),button('Dismiss',()=>{
      dismissedNotices.add(notice.id);
      row.remove();
      panel.hidden=!panel.children.length;
    }));
    return row;
  }));
  panel.hidden=!notices.length;
}
async function accountProfile() {
  const profile=await api('account/profile');
  byId('profileName').textContent=profile.fullName;
  if(profile.registrationNumber) byId('profileDetails').append(el('dt','Registration number'),el('dd',profile.registrationNumber));
  document.documentElement.classList.toggle('dark',profile.darkMode);
  byId('profileSettings').hidden=false;
  byId('paymentReminderSetting').hidden=!student;
  const settings=['notifications','menuUpdates','paymentReminders','darkMode'];
  for(const key of settings) byId('saveProfileSettings').elements[key].checked=profile[key];
  form('saveProfileSettings','Settings saved.',async(_,form)=>{
    const updates=Object.fromEntries(settings.map(key=>[key,form.elements[key].checked]));
    await api('account/settings','PUT',updates);
    document.documentElement.classList.toggle('dark',updates.darkMode);
    await accountNotices();
  });
  form('changeOwnPassword','Password changed. Use your new password the next time you sign in.',async(data,form)=>{
    await api('account/password','POST',data);
    form.reset();
  });
}
async function casesList() {
  const request=++caseRequest;
  const page=pages.cases;
  const path=(staff?'staff':'admin')+'/cases';
  const rows=await api(path+'?page='+page);
  if(request!==caseRequest) return;
  const snapshot=JSON.stringify([page,rows]);
  if(snapshot===caseSnapshot) return;
  caseSnapshot=snapshot;
  list('caseList',rows,'cases',casesList,r=>{
    const card=el('article');card.append(el('strong',r.kind+' · '+r.status+(r.escalated?' · Escalated':'')),el('p',r.body),el('small',r.ref));
    const next={OPEN:'IN_REVIEW',IN_REVIEW:'RESOLVED',RESOLVED:'CLOSED'}[r.status];
    if(next) card.append(button('Mark '+next,async()=>{await api(path+'/'+r.ref,'PATCH',{from:r.status,to:next});await casesList();},'Status updated to '+next+'.'));
    return card;
  },'No feedback or complaints yet.');
}
async function trackCase(ref) {
  const request=++trackingRequest;
  const progress=byId('progress');
  const result=await api('track','POST',{ref});
  if(request!==trackingRequest || byId('track').elements.ref.value.trim()!==ref) return;
  trackingRef=ref;
  const status=result.status+(result.escalated?' · Escalated':'');
  if(progress.textContent!==status) progress.textContent=status;
}
let refreshingDesk=false;
async function refreshVisibleDesk() {
  if(document.hidden || refreshingDesk) return;
  const visible=id=>!byId(id).hidden&&!byId(id).classList.contains('inactive-view');
  refreshingDesk=true;
  try {
    const jobs=[];
    if(session.integrated) jobs.push(accountNotices());
    if((student||staff)&&visible('dailyMenuPanel')) jobs.push(dailyMenus());
    if((staff||admin)&&visible('queue')) jobs.push(casesList());
    if(student&&trackingRef&&visible('trackingPanel')) jobs.push(trackCase(trackingRef));
    if(session.integrated&&student&&visible('billsPanel')) jobs.push(studentWeek());
    if(session.integrated&&admin&&visible('adminBillsPanel')) jobs.push(adminDaily());
    await Promise.allSettled(jobs);
  } finally {refreshingDesk=false;}
}
const attendanceGroups=[
  {id:'breakfast',group:'BREAKFAST',label:'Breakfast'},
  {id:'lunchDinner',group:'LUNCH_DINNER',label:'Lunch and dinner'}
];
async function attendanceList() {
  const [visits,summary]=await Promise.all([api('student/attendance'),api('student/attendance/summary')]);
  byId('attendanceMonth').textContent=dayLabel(summary.today,{month:'long',year:'numeric'});
  for(const {id} of attendanceGroups) {
    const status=summary[id+'Status'];
    byId(id+'Status').textContent='Currently '+status;
    byId(id+'Switch').classList.toggle('is-in',status==='IN');
    byId(id+'Switch').setAttribute('aria-checked',String(status==='IN'));
  }
  byId('attendanceTotal').textContent=summary.monthlyEntries;
  const recorded=new Set(summary.days.map(day=>day.day));
  byId('attendanceDays').replaceChildren(...Array.from({length:7},(_,i)=>{
    const date=dateOffset(summary.today,i-6), checked=recorded.has(date);
    const item=el('li'), mark=el('span',checked?'✓':'–');
    item.setAttribute('aria-label',dayLabel(date,{weekday:'long',day:'numeric',month:'short'})+(checked?', entry recorded':', no entry recorded'));
    mark.setAttribute('aria-hidden','true');
    mark.classList.toggle('present',checked);
    item.append(el('strong',dayLabel(date,{weekday:'short'})),mark);return item;
  }));
  const entries=visits.map(visit=>el('p',visit.scanType+' · '+visit.mealType+' · '+
    new Date(visit.scannedAt).toLocaleString(undefined,{timeZone:'Asia/Karachi'})));
  byId('visitList').replaceChildren(...(entries.length?entries:[el('p','No attendance recorded.')]));
}
async function attendanceRoster() {
  const filter=byId('rosterFilter').elements;
  const query=new URLSearchParams({day:filter.day.value,allStudents:String(filter.allStudents.checked)});
  const rows=await api((admin?'admin':'staff')+'/attendance/roster?'+query);
  byId('rosterCount').textContent=rows.length
    ? rows.length+(filter.allStudents.checked?' registered students':' students with entries')
    : 'No students recorded an entry on this date.';
  byId('rosterTable').hidden=!rows.length;
  byId('rosterRows').replaceChildren(...rows.map(row=>{
    const entry=el('tr');
    const heading=el('th',row.fullName+(row.active?'':' (inactive)'));heading.scope='row';
    const timestamp=row.lastScan?new Date(row.lastScan).toLocaleTimeString(undefined,campusTime):'—';
    entry.append(heading,...[row.username,row.breakfastStatus,row.lunchDinnerStatus,mealNames[row.meal]||'—',timestamp,row.entries].map(value=>el('td',String(value))));
    return entry;
  }));
}
function billText(bill) {
  return bill.id+' · '+bill.meals+' meal(s) · PKR '+(bill.payablePaisa/100).toFixed(2)+' · Due '+bill.due+' · '+bill.status;
}
function billCharges(bill) {
  if(!bill.projectTopiPaisa && !bill.internetPaisa) return [];
  return [
    ['Meal subtotal',bill.mealPaisa],['Project Topi',bill.projectTopiPaisa],['Internet',bill.internetPaisa],
    ['Service (2%)',bill.servicePaisa],['Gas (2%)',bill.gasPaisa]
  ].map(([label,paisa])=>[label,'PKR '+(paisa/100).toFixed(2)]);
}
function downloadBill(bill) {
  const lines=['GIKI Mess Bill','Bill: '+bill.id,'Month: '+bill.period,'Meal charges: '+bill.meals,
    ...billCharges(bill).map(([label,value])=>label+': '+value),
    'Amount due: PKR '+(bill.payablePaisa/100).toFixed(2),'Due: '+bill.due,'Status: '+bill.status];
  const url=URL.createObjectURL(new Blob([lines.join('\n')],{type:'text/plain;charset=utf-8'}));
  const link=el('a');link.href=url;link.download=bill.id+'.txt';link.click();
  setTimeout(()=>URL.revokeObjectURL(url),1000);
}
const rupees=paisa=>'PKR '+(paisa/100).toFixed(2);
function billTableRows(container,rows,heading,columns) {
  byId(container).replaceChildren(...rows.map(row=>{
    const tr=el('tr'), label=el('th',heading(row));
    label.scope='row';
    tr.append(label,...columns(row).map(value=>el('td',value)));
    return tr;
  }));
}
async function studentWeek() {
  const day=byId('weeklyBillFilter').elements.day.value;
  const week=await api('student/bills/weekly?day='+encodeURIComponent(day));
  if(day!==byId('weeklyBillFilter').elements.day.value) return;
  const format=date=>dayLabel(date,{day:'numeric',month:'short'});
  byId('weeklyBillPeriod').textContent=format(week.start)+' – '+format(week.end);
  byId('weeklyBillTotal').textContent='Week’s meal charges · '+rupees(week.totalPaisa);
  billTableRows('weeklyBillRows',week.days,row=>format(row.day),
    row=>[row.breakfastPaisa,row.lunchDinnerPaisa,row.totalPaisa].map(rupees));
}
async function adminDaily() {
  const day=byId('dailyBillFilter').elements.day.value;
  const rows=await api('admin/bills/daily?day='+encodeURIComponent(day));
  if(day!==byId('dailyBillFilter').elements.day.value) return;
  billTableRows('dailyBillRows',rows,row=>row.fullName,
    row=>[row.username,...[row.breakfastPaisa,row.lunchDinnerPaisa,row.totalPaisa].map(rupees)]);
}
async function billsList() {
  const bills=await api('student/bills');
  const entries=bills.map(bill=>{
    const row=el('article');row.className='student-bill';
    const heading=el('h3',dayLabel(bill.period+'-01',{month:'long',year:'numeric'}));
    const details=el('dl');
    for(const [title,value] of [['Bill number',bill.id],['Meal charges',bill.meals],...billCharges(bill),['Amount due','PKR '+(bill.payablePaisa/100).toFixed(2)],['Due date',bill.due],['Status',bill.status]]) {
      details.append(el('dt',title),el('dd',String(value)));
    }
    const buttons=el('div');buttons.className='actions';
    buttons.append(button('Download bill',()=>downloadBill(bill)));
    if(session.demo && bill.status!=='PAID' && bill.payablePaisa>0) {
      buttons.append(button('Simulate JazzCash payment',async()=>{
        await api('student/bills/'+encodeURIComponent(bill.id)+'/simulate-payment','POST');await billsList();
      },'Simulated payment recorded.'));
    }
    row.append(heading,details,buttons);
    return row;
  });
  byId('billList').replaceChildren(...(entries.length?entries:[el('p','No bills issued.')]));
}
async function adminBills() {
  const period=byId('adminBillFilter').elements.period.value;
  const rows=await api('admin/bills?period='+encodeURIComponent(period));
  byId('adminBillsTable').hidden=!rows.length;
  byId('adminBillsEmpty').hidden=!!rows.length;
  byId('adminBillRows').replaceChildren(...rows.map(row=>{
    const entry=el('tr'), name=el('th',row.fullName);name.scope='row';
    const amount=row.payablePaisa===null?'—':'PKR '+(row.payablePaisa/100).toFixed(2);
    entry.append(name,...[row.username,row.registrationNumber||'—',row.billId||'—',amount,row.due||'—',row.status||'Not issued'].map(value=>el('td',value)));
    return entry;
  }));
}
async function inventoryList() {
  const snapshot=await api('staff/inventory');
  const rows=snapshot.ingredients.map(item=>{
    const entry=el('article');
    entry.append(el('strong',item.name+(item.low?' · Low stock':'')),
      el('p',item.stockGrams+' / '+item.capacityGrams+' g in stock · Daily forecast '+item.forecastGrams+' g'));
    const update=el('form'), stock=el('input');
    stock.type='number';stock.min='0';stock.max=String(item.capacityGrams);stock.required=true;
    stock.value=String(item.stockGrams);
    update.append(field('Counted stock (g)',stock),el('button','Save count'));
    update.addEventListener('submit',action('Stock count saved.',async()=>{
      await api('staff/inventory/'+item.id+'/stock','PUT',{stockGrams:stock.valueAsNumber});await inventoryList();
    }));
    entry.append(update);return entry;
  });
  const counts=snapshot.today.map(meal=>meal.mealType+' '+meal.entries).join(' · ');
  rows.unshift(el('p',counts?'Today’s entries · '+counts:'No meal entries recorded today.'));
  byId('inventoryList').replaceChildren(...(rows.length?rows:[el('p','No ingredients tracked.')]));
  const alerts=snapshot.alerts.map(alert=>el('p',alert.name+' · '+alert.stockGrams+' g remaining · '+new Date(alert.occurredAt).toLocaleString()));
  byId('inventoryAlerts').replaceChildren(...(alerts.length?alerts:[el('p','No low-stock alerts.')]));
}
async function mealWindows() {
  const windows=await api('admin/meal-windows');
  const editor=byId('mealWindows');
  const fields=windows.map(window=>{
    const start=el('input'), end=el('input');
    for(const [input,value] of [[start,window.startsAt],[end,window.endsAt]]) {
      input.type='time';input.step='1';input.required=true;input.value=value;
    }
    editor.append(field(window.mealType+' start',start),field(window.mealType+' end',end));
    return {mealType:window.mealType,start,end};
  });
  editor.append(el('button','Save meal windows'));
  editor.onsubmit=action('Meal scan windows saved.',()=>api('admin/meal-windows','PUT',
    fields.map(({mealType,start,end})=>({mealType,startsAt:start.value,endsAt:end.value}))));
}
async function integrationPanels() {
  byId('scanPanel').hidden=!staff;byId('issuePanel').hidden=!admin;
  byId('adminBillsPanel').hidden=!admin;
  byId('attendancePanel').hidden=!student;byId('billsPanel').hidden=!student;
  byId('rosterPanel').hidden=!(staff||admin);
  byId('rosterFilter').elements.day.value=session.today;
  form('rosterFilter',null,attendanceRoster);
  form('terminalScan',null,async(v,f)=>{
    byId('scanResult').textContent='';
    const scan=await api('staff/attendance','POST',v);
    byId('scanResult').textContent=scan.scanType+' · '+scan.mealType+' · '+scan.studentName;f.reset();
    await attendanceRoster();
  });
  byId('issueBill').elements.period.value=byId('adminBillFilter').elements.period.value=session.today.slice(0,7);
  byId('weeklyBillFilter').elements.day.value=byId('dailyBillFilter').elements.day.value=session.today;
  form('weeklyBillFilter',null,studentWeek);
  form('dailyBillFilter',null,adminDaily);
  form('issueBill','Bill calculated. Students can download it after the month ends.',async v=>{
    byId('issuedBill').textContent=billText(await api('admin/bills','POST',v));
    if(admin) {byId('adminBillFilter').elements.period.value=v.period;await adminBills();}
  });
  form('adminBillFilter',null,adminBills);
  byId('refreshAttendance').onclick=action('Attendance refreshed.',attendanceList);
  for(const {id,group,label} of attendanceGroups) {
    const toggle=byId(id+'Switch');
    toggle.onclick=action(null,async()=>{
      const status=toggle.getAttribute('aria-checked')==='true'?'OUT':'IN';
      try {
        const result=await api('student/attendance/status','POST',{status,group});
        await attendanceList();say(label+' '+result.scanType+' recorded.');
      } catch(error) {
        await attendanceList().catch(()=>{});throw error;
      }
    });
  }
  byId('refreshBills').onclick=action('Bills refreshed.',()=>Promise.all([studentWeek(),billsList()]));
  byId('inventoryPanel').hidden=!staff;
  form('addIngredient','Ingredient added.',async(v,f)=>{
    const item=Object.fromEntries(Object.entries(v).map(([key,value])=>[key,key==='name'?value:Number(value)]));
    await api('staff/inventory','POST',item); f.reset(); await inventoryList();
  });
  byId('refreshInventory').onclick=action('Inventory refreshed.',inventoryList);
  if(staff) await inventoryList();
  byId('mealWindowsPanel').hidden=!admin;
  if(admin) await Promise.all([mealWindows(),adminBills()]);
  if(student) await Promise.all([attendanceList(),billsList()]);
  if(staff||admin) await attendanceRoster();
}
function renderWelcome() {
  byId('welcome').hidden=false;
  byId('loginRegister').hidden=!session.integrated;
  const login=byId('loginForm');
  login.elements._csrf.value=session.csrf;
  byId('adminLoginForm').elements._csrf.value=session.csrf;
  byId('staffLoginForm').elements._csrf.value=session.csrf;
  let lastSignin='login';
  for(const id of session.integrated?['loginForm','staffLoginForm','adminLoginForm']:[]) {
    const form=byId(id);
    const submit=form.querySelector('button');
    const help=el('div');help.className='login-help';
    const remember=el('input');remember.type='checkbox';remember.name='remember-me';remember.value='true';
    const recover=el('a','Forgot password?');recover.href='#recover';
    help.append(field('Keep me logged in',remember),recover);
    submit.before(help);
  }
  for(const input of byId('welcome').querySelectorAll('input[type=password]')) {
    const label=input.closest('label');
    const passwordField=el('div');passwordField.className='password-field';
    const wrapper=el('span');wrapper.className='password-control';
    const reveal=el('button');reveal.type='button';reveal.className='password-eye';
    reveal.setAttribute('aria-label','Show password');reveal.setAttribute('aria-pressed','false');
    const eye=el('span');eye.setAttribute('aria-hidden','true');reveal.append(eye);
    input.id=input.form.id+'-'+input.name;
    label.htmlFor=input.id;
    label.before(passwordField);passwordField.append(label,wrapper);wrapper.append(input,reveal);
    reveal.onclick=()=>{
      const visible=input.type==='password';input.type=visible?'text':'password';
      reveal.setAttribute('aria-label',visible?'Hide password':'Show password');
      reveal.setAttribute('aria-pressed',String(visible));
    };
  }
  const tracking=byId('trackingPanel');
  tracking.classList.add('auth-card');
  byId('authNotice').before(tracking);
  function route() {
    const requested=location.hash.slice(1);
    const selected=['login','staff','admin','tracking'].includes(requested)||['register','recover'].includes(requested)&&session.integrated
      ? requested : 'landing';
    if(['login','staff','admin'].includes(selected)) lastSignin=selected;
    byId('backToSignin').href='#'+lastSignin;
    for(const [key,panel] of Object.entries({landing:byId('landing'),login:byId('login'),staff:byId('staff'),admin:byId('admin'),register:byId('register'),recover:byId('recover'),tracking})) {
      panel.hidden=key!==selected;
    }
    say('');
  }
  window.addEventListener('hashchange',route);
  form('resetForm',null,async(data,reset)=>{
    if(data.password!==data.confirmPassword) throw Error('Passwords must match.');
    await api('reset-password','POST',data);
    reset.reset();
    history.replaceState(null,'','/#'+lastSignin);
    route();say('Password updated. Sign in with your new password.');
  });
  form('registerForm',null,async(data,registration)=>{
    if(data.password!==data.confirmPassword) throw Error('Passwords must match.');
    await api('register','POST',data);
    registration.reset();
    login.elements.username.value=data.username;
    history.replaceState(null,'','/#login');
    route();
    say('Account created. Sign in with your new password.');
    login.elements.password.focus();
  });
  route();
  if(new URLSearchParams(location.search).has('login')) say('Check your username, password, and selected sign-in screen.',true);
}
function renderDesk() {
  const views=[
    {key:'menu',label:'Mess Menu',panels:['dailyMenuPanel','draft','menus']},
    {key:'attendance',label:'Mess In / Out',panels:['attendancePanel','rosterPanel','scanPanel']},
    {key:'billing',label:'Bill',panels:['billsPanel','adminBillsPanel','issuePanel']},
    {key:'complaints',label:'Complaints',panels:['submitPanel','trackingPanel','queue']},
    {key:'inventory',label:'Inventory',panels:['inventoryPanel']},
    {key:'schedule',label:'Meal windows',panels:['mealWindowsPanel']},
    {key:'recovery',label:'Account recovery',panels:['accountRecoveryPanel']},
    {key:'rules',label:'Rules / FAQs',panels:['rulesPanel']},
    {key:'profile',label:'Profile',panels:['profilePanel']}
  ];
  byId('profilePanel').hidden=byId('rulesPanel').hidden=false;
  const available=views.filter(view=>view.panels.some(id=>!byId(id).hidden));
  const role=staff?'Staff':admin?'Administrator':'Student';
  byId('deskRole').textContent=role;
  if(!session.integrated) byId('profileName').textContent=session.name;
  byId('profileAvatar').textContent=session.name.slice(0,1).toUpperCase();
  byId('profileDetails').append(el('dt','Username'),el('dd',session.name),el('dt','Account type'),el('dd',role));
  const links=new Map();
  for(const view of available) {
    const link=el('a');link.href='#'+view.key;
    link.append(el('span',view.label));
    links.set(view.key,link);byId('deskNav').append(link);
  }
  function route() {
    const selected=available.find(view=>view.key===location.hash.slice(1))||available[0];
    for(const view of available) {
      for(const id of view.panels) byId(id).classList.toggle('inactive-view',view!==selected);
      if(view===selected) links.get(view.key).setAttribute('aria-current','page');
      else links.get(view.key).removeAttribute('aria-current');
    }
    byId('deskTitle').textContent=selected.label;
    say('');
    void refreshVisibleDesk();
  }
  window.addEventListener('hashchange',route);route();
}
async function start() {
  session=await api('session');
  staff=session.roles.includes('ROLE_STAFF');student=session.roles.includes('ROLE_STUDENT');admin=session.roles.includes('ROLE_ADMIN');
  byId('track').elements.ref.addEventListener('input',()=>{
    trackingRef='';
    trackingRequest++;
    byId('progress').textContent='';
  });
  form('track','Tracking status updated.',v=>trackCase(v.ref.trim()));
  if(!session.name) {renderWelcome();return;}
  byId('accountRecoveryPanel').hidden=!(admin&&session.integrated);
  form('issueResetCode',null,async data=>{
    byId('issuedResetCode').textContent='';
    const result=await api('admin/reset-codes','POST',data);
    byId('issuedResetCode').textContent='Reset code (15 minutes): '+result.code;
  });
  byId('desk').hidden=false;
  const account=byId('account');
  if(session.name) {
    const signout=el('form');signout.method='post';signout.action='/logout';
    const token=el('input');token.type='hidden';token.name='_csrf';token.value=session.csrf;
    signout.append(el('span',session.name),token,el('button','Sign out'));account.append(signout);
  } else {const a=el('a','Sign in');a.href='/login';account.append(a);}
  for(const [id,show] of Object.entries({dailyMenuPanel:student||staff,menus:admin||staff,draft:admin||staff,submitPanel:student,queue:admin||staff})) byId(id).hidden=!show;
  form('filter',null,async()=>{pages.menu=0;await menuList();});
  form('create','Draft saved. Publish it to show students and staff.',async(v,f)=>{await api((admin?'admin':'staff')+'/menus','POST',{...v,special:f.elements.special.checked});f.reset();f.elements.day.value=session.today;byId('filter').reset();pages.menu=0;await menuList();});
  form('menuImport',null,async(v,f)=>{
    const result=await importMenuFile(v.file);f.reset();byId('filter').reset();pages.menu=0;
    await refreshMenus();say(result.published+' menu entries published for students and staff.');
  });
  byId('create').elements.day.value=session.today;
  byId('browseMenuDay').onchange=action(null,dailyMenus);
  byId('refreshPublishedMenu').onclick=action('Menu refreshed.',dailyMenus);
  byId('weeklyMenu').onclick=action(null,async()=>{weeklyMenu=!weeklyMenu;try {await dailyMenus();} catch(err) {weeklyMenu=!weeklyMenu;throw err;}});
  form('submitCase','Submission received. Save your tracking reference.',async(v,f)=>{
    const r=await api('student/feedback','POST',v);f.reset();byId('receipt').textContent='Private reference: '+r.ref;byId('track').elements.ref.value=r.ref;
    await trackCase(r.ref);
  });
  byId('refreshCases').onclick=action('Case list refreshed.',casesList);
  if(student||staff||admin) await refreshMenus();if(staff||admin) await casesList();
  if(session.integrated) await Promise.all([integrationPanels(),accountProfile()]);
  renderDesk();
  document.addEventListener('visibilitychange',refreshVisibleDesk);
  window.setInterval(refreshVisibleDesk,10000);
}
start().catch(err=>{if(byId('desk').hidden) byId('welcome').hidden=false;say(err.message,true);});
