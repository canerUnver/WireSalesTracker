-- The web UI is Turkish: the default EXW named place becomes "Fabrika". A value a manager already changed is left alone.
update setting set value = 'Fabrika' where key = 'quote.defaultPlace.EXW' and value = 'Plant gate';
update setting set value = 'İzmir' where key = 'quote.defaultPlace.FOB' and value = 'Izmir';
