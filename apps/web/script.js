const menu=document.querySelector('.menu');menu?.addEventListener('click',()=>document.querySelector('.top').classList.toggle('open'));
const accept=document.querySelector('#accept'),btn=document.querySelector('#downloadBtn'),msg=document.querySelector('#downloadMsg');
accept?.addEventListener('change',()=>{btn.disabled=!accept.checked;msg.textContent=accept.checked?'Votre accord est requis pour poursuivre. Le téléchargement sera activé après publication de la version stable.':'Le téléchargement n’est pas encore ouvert. Aucune version publique n’a été publiée.'});
btn?.addEventListener('click',()=>{msg.textContent='Aucun APK public stable n’est encore publié. Revenez lorsque la version officielle sera disponible.';});
