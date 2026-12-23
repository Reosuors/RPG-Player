# Exercises equivalent standard XP, VX, and VX Ace APIs without game files or saves.
module Graphics
  def self.update(*_); :base; end
end
module PadPort
  def self.rgss_version; @version || 1; end
  def self.rgss_version=(v); @version=v; end
end
class Scene_Map; end
class Scene_Title; end
class Actor
  attr_accessor :hp
  def initialize; @hp=5; @states=[]; end
  def id; 4; end
  def name; 'Mira'; end
  def recover_all; @hp=100;end
  def state?(id); @states.include?(id);end
  def add_state(id); @states << id unless state?(id);end
  def remove_state(id); @states.delete(id);end
end
class Party
  attr_reader :gold
  def initialize(actor);@actor=actor;@gold=30;@quantity=Hash.new(0);end
  def actors; [@actor];end
  alias members actors
  def max_gold; 600;end
  def gain_gold(amount);@gold=[max_gold,@gold+amount].min;end
  def item_number(item);@quantity[item];end
  def gain_item(item,amount);@quantity[item]+=amount;end
  alias weapon_number item_number
  alias armor_number item_number
  alias gain_weapon gain_item
  alias gain_armor gain_item
end
Entry=Struct.new(:id,:name,:key_item?)
$scene=Scene_Map.new
$game_map=Object.new
actor=Actor.new
$game_party=Party.new(actor)
$data_items=[nil,Entry.new(1,'Potion',false),Entry.new(2,'Quest key',true)]
$data_weapons=[nil,Entry.new(1,'Sword',false)]
$data_armors=[nil,Entry.new(1,'Shield',false)]
$data_states=[nil,Entry.new(1,'Knockout',false),Entry.new(2,'Poison',false)]
# In Ruby/WASM the runner supplies the script separately before these tests.
load File.expand_path('../app/src/main/assets/rgss/padport_cheats.rb',__dir__) unless defined?(PadPortOfflineCheats)
module Graphics
 class << self
  alias_method :game_alias_update, :update
  def update(*args);game_alias_update(*args);end
 end
end
raise 'Frame alias recursion' unless 30.times.all? { Graphics.update == :base }
c=PadPortOfflineCheats
raise 'Catalog failed' unless c.list('actor')==[[4,'Mira']] && c.list('item')==[[1,'Potion']] && c.list('state')==[[2,'Poison']]
raise 'XP item' unless c.apply('item',1,0)=='done' && $game_party.item_number(1)==1
raise 'XP weapon' unless c.apply('weapon',1,0)=='done' && $game_party.weapon_number(1)==2
(2..3).each do |v|
  PadPort.rgss_version=v
  raise 'Object-based item' unless c.apply('item',1,0)=='done' && $game_party.item_number($data_items[1])==v-1
  raise 'Object-based equipment' unless c.apply('armor',1,0)=='done'
end
raise 'Protect key item/death state' unless c.apply('item',2,0)=='unavailable' && c.apply('add-state',1,4)=='unavailable'
raise 'Effect' unless c.apply('add-state',2,4)=='done' && actor.state?(2) && c.apply('remove-state',2,4)=='done' && !actor.state?(2)
raise 'Recover' unless c.apply('recover')=='done' && actor.hp==100
raise 'Gold cap' unless c.apply('gold')=='done' && $game_party.gold==600 && c.apply('gold')=='max'
$scene=Scene_Title.new
raise 'State at title screen changed' unless c.list('item')==[] && c.apply('recover')=='unavailable'
puts 'RGSS XP/VX/VX Ace simulated stock interfaces pass, including Graphics alias chain.'
