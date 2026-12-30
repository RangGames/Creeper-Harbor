'use strict';
// Local integration fixture only. Do not read the site's production configuration.
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const crypto = require('node:crypto');
const http = require('node:http');
const { Readable } = require('node:stream');
const assert = require('node:assert/strict');
const root = path.resolve(process.argv[2]);
const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'pearl-fixture-'));
const user = {uuid:'a'.repeat(32), name:'Test'};
Object.assign(process.env, {
  PAYMENTS_FILE: path.join(dir,'orders.json'), ADMIN_UUIDS:user.uuid,
  GRANT_API_TOKEN:'fixture-test-credential-not-live', CARD_PROVIDER:'payapp',
  PAYAPP_USERID:'fixture', PAYAPP_LINKKEY:'key', PAYAPP_LINKVAL:'value', PAYAPP_REQUESTKEY:'mock'
});
global.fetch = async () => { throw Error('Network disabled'); };
const payments = require(path.join(root,'lib/payments'));
const store = require(path.join(root,'lib/store'));
const config = require(path.join(root,'lib/config'))();
config.donationsClosed = true;

async function post(url, fields) {
  const req = Readable.from([Buffer.from(new URLSearchParams(fields).toString())]);
  Object.assign(req,{url,method:'POST',headers:{host:'www.creeper.wiki','content-type':'application/x-www-form-urlencoded'}});
  const res = {writeHead(status,h){this.status=status;},end(body){this.body=body;}};
  if(url===payments.payappPath)await payments.handlePayapp(req,res);
  else await payments.handle(req,res,url,{user, page(){throw Error('rejected');}});
  return res;
}
(async()=>{
  assert.equal((await post('/donate/card',{amount:'9900',agree:'on'})).status,303);
  const o = store.load().orders[0];
  const data = {userid:'fixture',linkkey:'key',linkval:'value',price:o.amount,pay_type:'1',
                var1:o.id,var2:o.payappNonce,mul_no:'137',payurl:'https://payapp.kr/fixture'};
  assert.equal((await post(payments.payappPath,{...data,pay_state:'1'})).body,'SUCCESS');
  const responsedate='20261229010000';
  const hash=crypto.createHash('sha256').update('fixture'+responsedate+'mock').digest('hex');
  for(let i=0;i<2;i++)assert.equal((await post(payments.payappPath,{...data,pay_state:'4',responsedate,hash})).body,'SUCCESS');
  config.bankTransfer = {...config.bankTransfer,enabled:true,bank:'테스트',account:'000-000-0001',holder:'테스트'};
  assert.equal((await post('/donate/bank',{amount:'5010',depositor:'테스트',agree:'on'})).status,303);
  const bank=store.load().orders.find(row=>row.method==='bank');
  assert.equal((await post('/admin/payments/orders/'+bank.id+'/approve',{})).status,303);
  assert.equal(store.load().grants.length,2);
  let canceled = false;
  global.fetch = async (_, opts) => {
    assert.equal(opts.body.get('cmd'), 'paycancel');
    assert.equal(opts.body.get('mul_no'), '137');
    assert.equal(canceled, false);
    canceled = true;
    return new Response('state=1');
  };
  const server = http.createServer(async (req,res)=>{
    if(req.url === '/api/grants/fixture-refund') {
      await post('/admin/payments/orders/'+o.id+'/refund',{});
      res.end(JSON.stringify({queued:o.pearlRefund?.phase === 'hold'}));
      return;
    }
    payments.handle(req,res,req.url,{user:null}).catch(()=>{res.writeHead(500);res.end();});
  });
  server.listen(0,'127.0.0.1',()=>console.log(server.address().port));
  function stop(){server.close();fs.rmSync(dir,{recursive:true,force:true});process.exit();}
  process.on('SIGTERM',stop);
  setTimeout(stop,60000).unref();
})().catch(err=>{console.error(err.message);process.exitCode=1;});
