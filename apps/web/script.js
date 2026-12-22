const menu=document.querySelector('.menu');menu?.addEventListener('click',()=>document.querySelector('.top').classList.toggle('open'));
const accept=document.querySelector('#accept'),btn=document.querySelector('#downloadBtn'),msg=document.querySelector('#downloadMsg');
const apkUrl='https://github.com/Arthur-Leywin13/movieHub/releases/download/v191/MoviesHub.apk';
accept?.addEventListener('change',()=>{btn.disabled=!accept.checked;msg.textContent=accept.checked?'Conditions acceptées. Vous pouvez télécharger MoviesHub v191.':'Cochez la case pour accepter les conditions et activer le téléchargement.'});
btn?.addEventListener('click',()=>{if(!accept?.checked){msg.textContent='Veuillez accepter les conditions et la politique de confidentialité.';return;}window.location.href=apkUrl;});
