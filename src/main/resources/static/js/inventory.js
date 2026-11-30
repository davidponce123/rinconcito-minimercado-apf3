// Consulta remota: una respuesta anterior nunca reemplaza filtros más recientes.
let inventoryPending, inventoryTimer;
document.addEventListener('input',event=>{
 const form=event.target.closest('#inventory-filters');
 if(form){clearTimeout(inventoryTimer);inventoryPending?.abort();inventoryTimer=setTimeout(async()=>{
   const controller=new AbortController();inventoryPending=controller;
   const url=new URL(form.action);url.search=new URLSearchParams(new FormData(form)).toString();
   url.searchParams.set("fragment","true");
   const focusName=event.target.name,position=event.target.selectionStart;
   try{const r=await fetch(url,{signal:controller.signal,headers:{Accept:'text/html'}});if(!r.ok)throw Error();const html=await r.text();
    if(inventoryPending!==controller)return;const next=new DOMParser().parseFromString(html,'text/html').querySelector('#inventory-content');
    if(!next)return;document.querySelector('#inventory-content').replaceWith(next);url.searchParams.delete('fragment');history.replaceState(null,'',url);
    const input=document.querySelector('#inventory-filters [name="'+focusName+'"]');input?.focus();if(input?.type==='search'&&position!==null)input.setSelectionRange(position,position);
   }catch(e){if(e.name!=='AbortError')form.querySelector('button').textContent='Reintentar búsqueda';}
 },240);}
 const before=document.querySelector('#stock-before');if(before){const f=before.closest('section').querySelector('form'),q=Number(f.quantity.value),b=Number(before.textContent);const delta=f.mode.value==='RECUENTO'?q-b:f.mode.value==='REDUCIR'?-q:q;document.querySelector('#adjust-preview').textContent='Anterior: '+b+' · Ajuste: '+delta+' · Resultado: '+(b+delta);f.quantity.setCustomValidity(b+delta<0?'El stock no puede quedar negativo':'');}
});
