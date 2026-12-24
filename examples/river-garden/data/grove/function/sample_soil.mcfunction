# Run with execute positioned X Y Z at a soil block. Read grove:measurements soil.
data modify storage grove:measurements soil set value {valid:0b}
execute store success storage grove:measurements soil.valid byte 1 store result storage grove:measurements soil.quality int 1 run terravita read soil.quality ~ ~ ~
execute if data storage grove:measurements {soil:{valid:1b}} store result storage grove:measurements soil.moisture int 1 run terravita read soil.moisture ~ ~ ~
execute if data storage grove:measurements {soil:{valid:1b}} store result storage grove:measurements soil.nutrients int 1 run terravita read soil.nutrients ~ ~ ~
execute if data storage grove:measurements {soil:{valid:1b}} store result storage grove:measurements soil.ph int 1 run terravita read soil.ph ~ ~ ~
