module.exports=function(g,A,p,x,y,w,h){

 const a=A[p],sw=a.width,sh=a.height
 if(w===sw&&h===sh){g.drawImage(a,x,y);return}
 const l=Math.min(3,Math.floor((w-1)/2)),r=l,t=Math.min(3,Math.floor((h-1)/2)),b=Math.min(5,h-t-1)
 for(let [u,uw,xx,ww] of [[0,l,0,l],[Math.floor(sw/2),1,l,w-l-r],[sw-r,r,w-r,r]])
 for(let [v,vh,yy,hh] of [[0,t,0,t],[Math.floor(sh/2),1,t,h-t-b],[sh-b,b,h-b,b]])
 if(ww&&hh)g.drawImage(a,u,v,uw,vh,x+xx,y+yy,ww,hh)
}
