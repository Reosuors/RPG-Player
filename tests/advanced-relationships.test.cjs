const {test}=require('node:test');
const assert=require('node:assert/strict');
const vm=require('node:vm');
const fs=require('node:fs');
const src=fs.readFileSync(require('node:path').join(__dirname,'../app/src/main/assets/local-cheats.js'),'utf8');
function fixture(engine){
    const ctx=vm.createContext({__PADPORT_CONFIG__:{engine}});
    const run=s=>vm.runInContext(s,ctx);
    run(`var window=this;
        function Scene_Map(){};var SceneManager={_scene:new Scene_Map(),isSceneChanging:()=>false};
        var $gameMap={isEventRunning:()=>false},$gameParty={members:()=>[{}]};
        var $dataActors=[null,{id:1,name:'Fixture',faceName:'Actor1',faceIndex:2},{id:2,name:'Partner'}];
        var $dataSystem={variables:[null,'Affection Points','@padport-rel/1/love/0/100','@padport-rel/1/trust/-30/60','@padport-rel/2/respect/0/50','@padport-rel/2/respect/-10/100','@padport-rel/2/hate/0/10','@padport-rel/12/friendship/0/100']};
        var cells={1:60,2:40,3:10,4:22,5:35,6:100,7:4};
        var $gameVariables={value(id){return cells[id]??0},setValue(id,value){cells[id]=value}};`);
    run(src);return run;
}
for(const engine of ['MV','MZ']){
    test(`${engine}: explicit relationships edit real independent engine data and fail closed`,()=>{
        const run=fixture(engine);
        assert.equal(run(`JSON.stringify(PadPortLocalCheats.relationships().map(r=>[r.id,r.kind,r.value,r.faceIndex]))`),'[[2,"love",40,2],[3,"trust",10,2]]');
        assert.equal(run(`JSON.stringify(PadPortLocalCheats.list('variable'))`),'[[1,"Affection Points",60]]');
        assert.equal(run(`PadPortLocalCheats.apply('relationship',1,0,41,60)`),'unavailable');
        assert.equal(run(`PadPortLocalCheats.apply('variable',2,0,50,40)`),'unavailable');
        assert.equal(run(`PadPortLocalCheats.apply('relationship',2,0,101,40)`),'unavailable');
        assert.equal(run(`PadPortLocalCheats.apply('relationship',2,0,70,39)`),'unavailable');
        assert.equal(run(`PadPortLocalCheats.apply('relationship',2,0,70,40)`),'done');
        assert.equal(run(`JSON.stringify([$gameVariables.value(2),$gameVariables.value(3)])`),'[70,10]');
        assert.equal(run(`PadPortLocalCheats.apply('pin-relationship',2,0,1,70)`),'done');
        assert.equal(run(`$gameVariables.setValue('2',1);$gameVariables.value(2)`),70);
        assert.equal(run(`Object.keys($gameVariables).includes('setValue')`),false,'pin wrapper is not serialized');
        assert.equal(run(`PadPortLocalCheats.apply('relationship',2,0,PadPortLocalCheats.relationships()[0].original,70)`),'done');
        assert.equal(run(`$gameVariables.setValue(2,3);$gameVariables.value(2)`),40);
        assert.equal(run(`PadPortLocalCheats.apply('reset-modes')`),'modes-reset');
        assert.equal(run(`$gameVariables.value(2)`),40);
        assert.equal(run(`$gameVariables.setValue(2,3);$gameVariables.value(2)`),3);
    });
}
test('no guessed or cross-engine relationship writes',()=>{
    const run=fixture('VX Ace');
    assert.equal(run(`PadPortLocalCheats.relationships().length`),0);
    assert.equal(run(`PadPortLocalCheats.apply('relationship',2,0,99,40)`),'unavailable');
    assert.equal(run(`$gameVariables.value(2)`),40);
});

test('art uses loaded database metadata and runtime actor face, not guessed custom art',()=>{
    const run=fixture('MZ');
    run(`$gameParty.members=()=>[{actorId:()=>1,faceName:()=> 'CurrentFace',faceIndex:()=>3}];
        var $dataItems=[null,{id:1,iconIndex:2}],$dataWeapons=[null,{id:1,iconIndex:3}],$dataArmors=[null,{id:1,iconIndex:4}],
            $dataSkills=[null,{id:1,iconIndex:5}],$dataStates=[null,{id:1,iconIndex:6},{id:2,iconIndex:0}];`);
    assert.equal(run(`JSON.stringify(PadPortLocalCheats.art('actor',1))`),'{"face":"CurrentFace","faceIndex":3}');
    assert.equal(run(`JSON.stringify(['item','weapon','armor','skill','state'].map(kind=>PadPortLocalCheats.art(kind,1).iconIndex))`),'[2,3,4,5,6]');
    assert.equal(run(`PadPortLocalCheats.art('state',2)`),null);
    assert.equal(run(`PadPortLocalCheats.art('variable',1)`),null);
});
