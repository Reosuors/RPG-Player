# Runtime helpers for standard single-player XP/VX/VX Ace. No save or script writes.
module PadPortOfflineCheats
  ROOT = ENV['PADPORT_CHEAT_DIR'].to_s
  REQUEST = File.join(ROOT, 'cheat-request.txt')
  REPLY = File.join(ROOT, 'cheat-reply.txt')
  EDITS = ['recover','gold','item','weapon','armor','add-state','remove-state'].freeze
  module_function

  def available_party
    return nil unless defined?(Scene_Map) && $game_party && $game_map
    scene = defined?(SceneManager) && SceneManager.respond_to?(:scene) ? SceneManager.scene : $scene
    return nil unless scene.is_a?(Scene_Map)
    return nil if $game_message && $game_message.respond_to?(:busy?) && $game_message.busy?
    return nil if $game_temp && $game_temp.respond_to?(:message_window_showing) && $game_temp.message_window_showing
    interpreter = $game_map.respond_to?(:interpreter) ? $game_map.interpreter : nil
    interpreter ||= $game_system.map_interpreter if $game_system && $game_system.respond_to?(:map_interpreter)
    return nil if interpreter && interpreter.respond_to?(:running?) && interpreter.running?
    party = $game_party
    members = party.respond_to?(:members) ? party.members : party.respond_to?(:actors) ? party.actors : nil
    return nil unless members.is_a?(Array) && !members.empty? && members.size <= 32
    [party, members]
  end

  def valid_id?(id)
    id.is_a?(Integer) && id > 0 && id <= 200000
  end

  def entry_name(entry)
    name = entry.respond_to?(:name) ? entry.name : nil
    name.is_a?(String) ? name.encode('UTF-8', invalid: :replace, undef: :replace).gsub(/[[:cntrl:]\u202a-\u202e\u2066-\u2069]/, '').strip[0,64] : ''
  end

  def table(kind)
    case kind
    when 'item'; $data_items
    when 'weapon'; $data_weapons
    when 'armor'; $data_armors
    when 'state'; $data_states
    end
  end

  def list(kind)
    context = available_party
    return [] unless context
    entries = kind == 'actor' ? context[1] : table(kind)
    return [] unless entries.is_a?(Array)
    result = []
    entries.first(200001).each do |e|
      next unless e && e.respond_to?(:id) && valid_id?(e.id)
      next if (kind == 'state' && e.id == 1) || (kind == 'item' && e.respond_to?(:key_item?) && e.key_item?)
      name = entry_name(e)
      result << [e.id, name] unless name.empty?
      break if result.size >= 550
    end
    result
  rescue StandardError
    []
  end

  def apply(action,id=nil,actor_id=nil)
    context = available_party
    return 'unavailable' unless EDITS.include?(action) && context
    party, members = context
    if action == 'recover'
      return 'unavailable' unless members.all? { |actor| actor.respond_to?(:recover_all) }
      members.each { |actor| actor.recover_all }
      return 'done'
    end
    if action == 'gold'
      return 'unavailable' unless party.respond_to?(:gold) && party.respond_to?(:gain_gold)
      before = party.gold
      return 'unavailable' unless before.is_a?(Integer) && before >= 0
      max = party.respond_to?(:max_gold) ? party.max_gold : nil
      return 'unavailable' if max && (!max.is_a?(Integer) || max < before)
      return 'max' if before == max
      party.gain_gold(max ? [1000, max - before].min : 1000)
      return party.gold > before ? 'done' : 'max'
    end
    return 'unavailable' unless valid_id?(id)
    if ['item','weapon','armor'].include?(action)
      collection = table(action)
      item = collection.is_a?(Array) ? collection[id] : nil
      return 'unavailable' unless item && item.respond_to?(:id) && item.id == id && !entry_name(item).empty?
      return 'unavailable' if action == 'item' && item.respond_to?(:key_item?) && item.key_item?
      if defined?(PadPort) && PadPort.respond_to?(:rgss_version) && PadPort.rgss_version == 1
        grant = {'item'=>:gain_item,'weapon'=>:gain_weapon,'armor'=>:gain_armor}[action]
        count = {'item'=>:item_number,'weapon'=>:weapon_number,'armor'=>:armor_number}[action]
        return 'unavailable' unless party.respond_to?(grant) && party.respond_to?(count)
        before = party.public_send(count,id)
        party.public_send(grant,id,1)
        return party.public_send(count,id) > before ? 'done' : 'unchanged'
      end
      return 'unavailable' unless party.respond_to?(:gain_item) && party.respond_to?(:item_number)
      before=party.item_number(item)
      party.gain_item(item,1)
      return party.item_number(item) > before ? 'done' : 'unchanged'
    end
    state=$data_states.is_a?(Array) ? $data_states[id] : nil
    actor=valid_id?(actor_id) ? members.find { |m| m.respond_to?(:id) && m.id == actor_id } : nil
    return 'unavailable' unless id != 1 && state && state.respond_to?(:id) && state.id == id && actor && actor.respond_to?(:state?)
    return 'unavailable' if actor.respond_to?(:death_state_id) && actor.death_state_id == id
    method=action == 'add-state' ? :add_state : :remove_state
    return 'unavailable' unless actor.respond_to?(method)
    old=actor.state?(id)
    actor.public_send(method,id)
    actor.state?(id) == old ? 'unchanged' : 'done'
  rescue StandardError
    'unavailable'
  end

  def parse_json(raw)
    return HTTPLite::JSON.parse(raw) if defined?(HTTPLite::JSON) && HTTPLite::JSON.respond_to?(:parse)
    require 'json'
    JSON.parse(raw)
  end

  def encode_json(data)
    return HTTPLite::JSON.stringify(data) if defined?(HTTPLite::JSON) && HTTPLite::JSON.respond_to?(:stringify)
    require 'json'
    JSON.generate(data)
  end

  def tick
    return if ROOT.empty?
    return unless File.file?(REQUEST)
    raw=File.binread(REQUEST,512)
    File.delete(REQUEST)
    serial,type,verb,id,actor=parse_json(raw)
    return unless valid_id?(serial) && ['apply','list'].include?(type)
    result=type == 'list' ? list(verb) : apply(verb,id,actor)
    tmp=REPLY+'.tmp'
    File.binwrite(tmp,encode_json([serial,result]))
    File.rename(tmp,REPLY)
  rescue StandardError, LoadError
    nil
  end
end

# Match normal RGSS alias chains, including game scripts that alias Graphics.update later.
if defined?(Graphics) && Graphics.respond_to?(:update)
  class << Graphics
    unless method_defined?(:padport_pre_cheat_update)
      alias_method(:padport_pre_cheat_update, :update)
      def update(*args, &block)
        @padport_cheat_frames=(@padport_cheat_frames.to_i+1)%10
        PadPortOfflineCheats.tick if @padport_cheat_frames==0
        padport_pre_cheat_update(*args, &block)
      end
    end
  end
end
